package io.github.mrafik92.quran

import android.content.res.AssetManager
import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.core.content.res.ResourcesCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.FileNotFoundException
import java.nio.ByteBuffer
import kotlin.math.min

/** Outline width for tajweed pages, as a fraction of the text size. Plain V2 pages are not outlined. */
internal const val TajweedStroke = 0.035f

internal data class MadaniWord(val key: VerseKey, val position: Int, val glyphs: String, val marker: Boolean)

internal sealed interface MadaniLine {
    data class Text(val words: List<MadaniWord>, val centered: Boolean) : MadaniLine
    data class Heading(val surah: Int) : MadaniLine
    data object Basmala : MadaniLine
}

internal data class MadaniPage(val lines: List<MadaniLine>, val font: Typeface, val tajweed: Boolean) {
    companion object {
        private const val BASE = "madani-local"

        // QCF V4 page fonts draw the same V2 glyph codes with the Complex's tajweed colors (COLR/CPAL).
        fun hasTajweed(assets: AssetManager) = exists(assets, "$BASE/tajweed/p1.ttf")

        private fun exists(assets: AssetManager, path: String) = try {
            assets.open(path).close()
            true
        } catch (_: FileNotFoundException) {
            false
        }

        fun read(assets: AssetManager, page: Int, tajweed: Boolean, dark: Boolean, cacheDir: File): MadaniPage? {
            val path = "$BASE/page-${page.toString().padStart(3, '0')}.json"
            val json = try {
                assets.open(path).bufferedReader().use { JSONObject(it.readText()) }
            } catch (_: FileNotFoundException) {
                return null
            }
            val fontPath = "$BASE/tajweed/p$page.ttf".takeIf { tajweed && exists(assets, it) }
                ?: "$BASE/p$page.ttf".takeIf { exists(assets, it) }
                ?: return null
            val lines = json.getJSONArray("lines")
            return MadaniPage(
                buildList {
                    for (row in 0 until lines.length()) {
                        val line = lines.getJSONObject(row)
                        when (line.getString("type")) {
                            "text" -> {
                                val words = line.getJSONArray("words")
                                add(MadaniLine.Text(
                                    words = List(words.length()) { index ->
                                        val word = words.getJSONObject(index)
                                        val (surah, ayah, position) = word.getString("location").split(':')
                                        MadaniWord(
                                            VerseKey(surah.toInt(), ayah.toInt()),
                                            position.toInt(),
                                            word.getString("qpcV2"),
                                            word.optString("kind") == "marker"
                                        )
                                    },
                                    centered = line.optBoolean("centered")
                                ))
                            }
                            "surah_name" -> add(MadaniLine.Heading(line.getJSONObject("decor").getInt("surah")))
                            "basmallah" -> add(MadaniLine.Basmala)
                        }
                    }
                },
                if (dark && fontPath.contains("/tajweed/")) {
                    Typeface.createFromFile(darkTajweedFont(assets, fontPath, cacheDir))
                } else {
                    Typeface.createFromAsset(assets, fontPath)
                },
                tajweed = fontPath.contains("/tajweed/")
            )
        }
    }
}

@Composable
internal fun rememberMadaniPage(page: Int, tajweed: Boolean): MadaniPage? {
    val context = LocalContext.current
    val assets = context.assets
    val dark = LocalMushafPalette.current.dark
    return key(page, tajweed, dark, assets) {
        produceState<MadaniPage?>(null) {
            value = withContext(Dispatchers.IO) { MadaniPage.read(assets, page, tajweed, dark, context.cacheDir) }
        }.value
    }
}

internal data class WordPosition(val word: MadaniWord, val x: Float, val bounds: Rect)
internal data class SelectionArea(val key: VerseKey, val bounds: Rect)
private data class LinePosition(
    val line: MadaniLine,
    val top: Float,
    val words: List<WordPosition> = emptyList(),
    /** Below 1 only for a line too wide to fit at the page's text size. */
    val scale: Float = 1f
)
private data class PageGeometry(
    val lines: List<LinePosition>,
    val selections: List<SelectionArea>,
    val lineHeight: Float,
    val paint: Paint
)

private fun layoutPage(page: MadaniPage, size: IntSize): PageGeometry {
    val width = size.width.toFloat()
    val lineHeight = min(size.height / 15f, width / 9.1f)
    val topInset = (size.height - lineHeight * page.lines.size) / 2f
    val edge = width * 0.015f
    val textWidth = width - edge * 2
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = page.font
        textSize = lineHeight * 0.86f
    }
    fun naturalWidth(line: MadaniLine.Text) =
        line.words.sumOf { paint.measureText(it.glyphs).toDouble() }.toFloat() +
            (line.words.size - 1) * paint.textSize * 0.085f
    // Size the page from a typical full line. The tajweed fonts have a few unusually wide lines, and fitting
    // the widest one would shrink every line on the page. Those lines are scaled down on their own below.
    val textLines = page.lines.filterIsInstance<MadaniLine.Text>()
    val typical = textLines.filterNot { it.centered }.map(::naturalWidth).sorted()
        .let { if (it.isEmpty()) textLines.maxOf(::naturalWidth) else it[it.size / 2] }
    paint.textSize *= min(1f, textWidth / typical)
    // The V4 tajweed calligraphy is finer than V2, so a hairline outline thickens it slightly.
    // The outline doesn't change word widths or line justification. Plain V2 pages keep the original weight.
    if (page.tajweed) {
        paint.style = Paint.Style.FILL_AND_STROKE
        paint.strokeJoin = Paint.Join.ROUND
        paint.strokeWidth = paint.textSize * TajweedStroke
    }
    val selections = mutableListOf<SelectionArea>()
    val lines = page.lines.mapIndexed { index, line ->
        val top = topInset + index * lineHeight
        if (line !is MadaniLine.Text) return@mapIndexed LinePosition(line, top)
        val scale = min(1f, textWidth / naturalWidth(line))
        val widths = line.words.map { paint.measureText(it.glyphs) * scale }
        val gap = if (line.centered || widths.size < 2) paint.textSize * 0.095f
            else (textWidth - widths.sum()) / (widths.size - 1)
        var right = if (line.centered || widths.size < 2) {
            (width + widths.sum() + gap * (widths.size - 1)) / 2
        } else {
            width - edge
        }
        val words = line.words.mapIndexed { wordIndex, word ->
            val wordWidth = widths[wordIndex]
            val left = right - wordWidth
            val area = Rect(
                left - if (wordIndex == widths.lastIndex) 0f else gap / 2,
                top,
                right + if (wordIndex == 0) 0f else gap / 2,
                top + lineHeight
            )
            val prior = selections.lastOrNull()
            if (prior?.key == word.key && prior.bounds.top == top) {
                selections[selections.lastIndex] = SelectionArea(word.key, Rect(
                    area.left, top, prior.bounds.right, top + lineHeight
                ))
            } else {
                selections += SelectionArea(word.key, area)
            }
            right = left - gap
            WordPosition(word, left, area)
        }
        LinePosition(line, top, words, scale)
    }
    return PageGeometry(lines, selections, lineHeight, paint)
}

@Composable
internal fun MadaniPageBody(
    page: MadaniPage,
    quran: Quran,
    selectedAyah: VerseKey?,
    shadedPassages: Set<VerseKey>,
    quarterStarts: Set<VerseKey>,
    outerMarginRight: Boolean,
    onAyah: (VerseKey) -> Unit,
    modifier: Modifier = Modifier
) {
    var measured by remember { mutableStateOf(IntSize.Zero) }
    val context = LocalContext.current
    val nextAyah by rememberUpdatedState(onAyah)
    val palette = LocalMushafPalette.current
    val amiri = remember(context) { ResourcesCompat.getFont(context, R.font.amiri_quran) }
    val geometry = remember(page, measured) {
        if (measured != IntSize.Zero) layoutPage(page, measured) else null
    }
    val ayat = remember(page) {
        page.lines.filterIsInstance<MadaniLine.Text>().flatMap { it.words }.map { it.key }.distinct()
    }
    Box(modifier.onSizeChanged { measured = it }) {
        val layout = geometry ?: return@Box
        Canvas(
            Modifier.fillMaxSize()
                .pointerInput(layout) {
                    detectTapGestures(
                        onTap = { point ->
                            layout.selections.firstOrNull { it.bounds.contains(point) }?.let { nextAyah(it.key) }
                        },
                        onLongPress = { point ->
                            layout.selections.firstOrNull { it.bounds.contains(point) }?.let { nextAyah(it.key) }
                        }
                    )
                }
                .semantics {
                    contentDescription = ayat.joinToString(" ") { quran.verses.getValue(it.surah)[it.ayah - 1].text }
                    customActions = ayat.map { key ->
                        CustomAccessibilityAction("Select ayah $key") {
                            nextAyah(key)
                            true
                        }
                    }
                }
        ) {
            layout.selections.forEach { area ->
                val color = when (area.key) {
                    selectedAyah -> palette.selection
                    in shadedPassages -> palette.passage
                    else -> return@forEach
                }
                drawRect(
                    color,
                    Offset(area.bounds.left, area.bounds.top),
                    Size(area.bounds.width, area.bounds.height)
                )
            }
            val paint = layout.paint
            val decoration = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = amiri
                textAlign = Paint.Align.CENTER
                textSize = layout.lineHeight * 0.49f
                color = palette.gold.toArgb()
            }
            drawIntoCanvas { canvas ->
                // Mark each hizb quarter in the outer margin beside the line where its ayah begins.
                val ornament = Paint(decoration).apply { textSize = 15.dp.toPx() }
                val marginX = if (outerMarginRight) size.width + 6.dp.toPx() else -6.dp.toPx()
                layout.lines.flatMap { row -> row.words.map { row to it.word.key } }
                    .distinctBy { it.second }
                    .filter { it.second in quarterStarts }
                    .forEach { (row, _) ->
                        drawInkCentered(canvas.nativeCanvas, "۞", marginX, row.top + layout.lineHeight / 2, ornament)
                    }
                layout.lines.forEach { row ->
                    val center = row.top + layout.lineHeight / 2
                    when (val line = row.line) {
                        is MadaniLine.Text -> {
                            val linePaint = if (row.scale == 1f) paint else Paint(paint).apply {
                                textSize *= row.scale
                                strokeWidth *= row.scale
                            }
                            val baseline = center - (linePaint.ascent() + linePaint.descent()) / 2
                            row.words.forEach { placed ->
                                linePaint.color = if (placed.word.marker) palette.gold.toArgb() else palette.ink.toArgb()
                                canvas.nativeCanvas.drawText(placed.word.glyphs, placed.x, baseline, linePaint)
                            }
                        }
                        // Amiri's line metrics are far taller than these short lines, so center the drawn letters instead.
                        is MadaniLine.Heading -> drawInkCentered(
                            canvas.nativeCanvas, quran.surahs[line.surah - 1].arabic, size.width / 2, center, decoration
                        )
                        MadaniLine.Basmala -> drawInkCentered(
                            canvas.nativeCanvas, quran.verses.getValue(1).first().text, size.width / 2, center, decoration
                        )
                    }
                }
            }
        }
    }
}

internal fun drawInkCentered(canvas: android.graphics.Canvas, text: String, x: Float, centerY: Float, paint: Paint) {
    val bounds = android.graphics.Rect()
    paint.getTextBounds(text, 0, text.length, bounds)
    canvas.drawText(text, x, centerY - bounds.exactCenterY(), paint)
}

/**
 * The QCF V4 fonts paint base letters from CPAL palette 0, which is black, and Android has no API to pick
 * another palette. Palette 1 is the fonts' own dark-mode palette. This writes a cached copy whose palette 0
 * points at palette 1's colors, with the base letter color warmed to the dark page ink.
 */
private fun darkTajweedFont(assets: AssetManager, fontPath: String, cacheDir: File): File {
    val target = File(cacheDir, "tajweed-dark/${fontPath.substringAfterLast('/')}")
    if (target.isFile) return target
    val bytes = assets.open(fontPath).use { it.readBytes() }
    val font = ByteBuffer.wrap(bytes)
    val tables = font.getShort(4).toInt() and 0xFFFF
    val cpal = (0 until tables).map { 12 + it * 16 }
        .firstOrNull { font.getInt(it) == 0x4350414C } // 'CPAL'
        ?.let { font.getInt(it + 8) }
        ?: error("No color palette in $fontPath")
    check((font.getShort(cpal + 4).toInt() and 0xFFFF) >= 2) { "No dark palette in $fontPath" }
    val records = cpal + font.getInt(cpal + 8)
    val darkStart = font.getShort(cpal + 14).toInt() and 0xFFFF
    font.putShort(cpal + 12, darkStart.toShort())
    // Color records are stored as blue, green, red, alpha.
    val ink = DarkMushaf.ink
    val base = records + darkStart * 4
    font.put(base, (ink.blue * 255).toInt().toByte())
    font.put(base + 1, (ink.green * 255).toInt().toByte())
    font.put(base + 2, (ink.red * 255).toInt().toByte())
    font.put(base + 3, 0xFF.toByte())
    target.parentFile?.mkdirs()
    val partial = File(target.parentFile, target.name + ".part")
    partial.writeBytes(bytes)
    check(partial.renameTo(target)) { "Could not cache $target" }
    return target
}
