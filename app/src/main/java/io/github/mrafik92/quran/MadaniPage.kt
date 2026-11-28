package io.github.mrafik92.quran

import android.content.res.AssetManager
import android.graphics.Paint
import android.graphics.Typeface
import android.util.LruCache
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
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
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

        /** Whether the local page layout is present, so words can be long-pressed for their meaning. */
        fun hasPages(assets: AssetManager) = exists(assets, "$BASE/page-001.json")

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
                if (fontPath.contains("/tajweed/")) {
                    Typeface.createFromFile(tajweedFont(assets, fontPath, dark, cacheDir))
                } else {
                    Typeface.createFromAsset(assets, fontPath)
                },
                tajweed = fontPath.contains("/tajweed/")
            )
        }
    }
}

// The study view shows several ayat from each page, so recently read pages are kept instead of parsed per ayah.
private val recentPages = LruCache<String, MadaniPage>(8)

@Composable
internal fun rememberMadaniPage(page: Int, tajweed: Boolean): MadaniPage? {
    val context = LocalContext.current
    val assets = context.assets
    val dark = LocalMushafPalette.current.dark
    val cacheKey = "$page:$tajweed:$dark"
    return key(page, tajweed, dark, assets) {
        produceState(recentPages[cacheKey]) {
            value = value ?: withContext(Dispatchers.IO) {
                MadaniPage.read(assets, page, tajweed, dark, context.cacheDir)?.also { recentPages.put(cacheKey, it) }
            }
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
    /** Blank space kept inside each side of the canvas beside full lines. */
    val edge: Float,
    val paint: Paint
)

private fun layoutPage(page: MadaniPage, size: IntSize): PageGeometry {
    val width = size.width.toFloat()
    // The text size is set by the width, so the 15 lines are spread over the height the page has, as in the
    // printed mushaf. A very tall window stops spreading them at about twice the text size.
    val lineHeight = min(size.height / 15f, width / 7.6f)
    val topInset = (size.height - lineHeight * page.lines.size) / 2f
    val edge = width * 0.005f
    val textWidth = width - edge * 2
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = page.font
        textSize = min(lineHeight, width / 9.1f) * 0.86f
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
    return PageGeometry(lines, selections, lineHeight, edge, paint)
}

@Composable
internal fun MadaniPageBody(
    page: MadaniPage,
    quran: Quran,
    selectedAyah: VerseKey?,
    shadedPassages: Set<VerseKey>,
    quarterStarts: Set<VerseKey>,
    outerMarginRight: Boolean,
    pressedWord: MadaniWord?,
    recall: RecallPractice?,
    onAyah: (VerseKey) -> Unit,
    onWord: (MadaniWord, Rect) -> Unit,
    modifier: Modifier = Modifier
) {
    var measured by remember { mutableStateOf(IntSize.Zero) }
    // Read only when a word is pressed, to give the card the word's place in the window.
    val placement = remember { arrayOfNulls<LayoutCoordinates>(1) }
    val context = LocalContext.current
    val nextAyah by rememberUpdatedState(onAyah)
    val showWord by rememberUpdatedState(onWord)
    val practice by rememberUpdatedState(recall)
    val order = remember(page) { page.recallOrder() }
    val nextHidden = recall?.nextHidden(order)
    val palette = LocalMushafPalette.current
    val amiri = remember(context) { ResourcesCompat.getFont(context, R.font.amiri_quran) }
    val geometry = remember(page, measured) {
        if (measured != IntSize.Zero) layoutPage(page, measured) else null
    }
    Box(modifier.onSizeChanged { measured = it }) {
        val layout = geometry ?: return@Box
        val bands = remember(layout, measured.width) {
            fullWidthHighlightBands(layout.selections, measured.width.toFloat())
        }
        val highlight = rememberAyahHighlight(bands, selectedAyah)
        val surahTitles = page.lines.filterIsInstance<MadaniLine.Heading>().associate { heading ->
            heading.surah to stringResource(R.string.surah_title, quran.surahs[heading.surah - 1].arabic)
        }
        val readingNodes = remember(layout, bands) {
            pageReadingNodes(bands, layout.lines.mapNotNull { row ->
                val bounds = Rect(0f, row.top, measured.width.toFloat(), row.top + layout.lineHeight)
                when (val line = row.line) {
                    is MadaniLine.Heading -> PageReadingNode.Heading(line.surah, bounds)
                    MadaniLine.Basmala -> PageReadingNode.Basmala(bounds)
                    is MadaniLine.Text -> null
                }
            })
        }
        Canvas(
            Modifier.fillMaxSize()
                .onGloballyPositioned { placement[0] = it }
                .pointerInput(layout) {
                    detectTapGestures(
                        onTap = { point ->
                            val recalling = practice
                            if (recalling?.tapReveals == true) {
                                recalling.revealNext(order)
                            } else {
                                layout.selections.firstOrNull { it.bounds.contains(point) }?.let { nextAyah(it.key) }
                            }
                        },
                        onLongPress = { point ->
                            // A hidden word's meaning would give it away, so long-pressing one starts practice
                            // from its ayah instead.
                            val pressed = layout.lines.asSequence().flatMap { it.words.asSequence() }
                                .firstOrNull { !it.word.marker && it.bounds.contains(point) }
                            val recalling = practice
                            when {
                                pressed == null -> Unit
                                recalling != null && recalling.isHidden(pressed.word.ref) -> recalling.onSelectStart(pressed.word.key)
                                else -> showWord(pressed.word, placement[0]?.inWindow(pressed.bounds) ?: pressed.bounds)
                            }
                        }
                    )
                }
        ) {
            // Keep the selection cue in the margin opposite the hizb markers.
            drawMushafHighlights(
                bands, highlight.value, shadedPassages, palette, cueOnRight = !outerMarginRight, fill = recall == null
            )
            val paint = layout.paint
            if (pressedWord != null) {
                layout.lines.firstNotNullOfOrNull { row ->
                    row.words.firstOrNull { it.word == pressedWord }?.let { row to it }
                }?.let { (row, placed) ->
                    val width = paint.measureText(placed.word.glyphs) * row.scale
                    drawPressedWord(placed.x, row.top, placed.x + width, row.top + layout.lineHeight, palette)
                }
            }
            drawIntoCanvas { canvas ->
                // Mark each hizb quarter in the outer margin beside the line where its ayah begins, centered in
                // the gap between the line's end and the screen edge.
                val gap = MushafPagePadding.toPx() + layout.edge
                val offset = (MushafPagePadding.toPx() - layout.edge) / 2
                val marginX = if (outerMarginRight) size.width + offset else -offset
                val markSize = min(10.dp.toPx(), gap - 1.dp.toPx())
                layout.lines.flatMap { row -> row.words.map { row to it.word.key } }
                    .distinctBy { it.second }
                    .filter { it.second in quarterStarts }
                    .forEach { (row, _) ->
                        drawHizbMark(
                            canvas.nativeCanvas, marginX, row.top + layout.lineHeight / 2, markSize, amiri,
                            palette.gold.toArgb()
                        )
                    }
                layout.lines.forEach { row ->
                    val center = row.top + layout.lineHeight / 2
                    when (val line = row.line) {
                        is MadaniLine.Text -> {
                            val linePaint = if (row.scale == 1f) paint else Paint(paint).apply {
                                textSize *= row.scale
                            }
                            val baseline = center - (linePaint.ascent() + linePaint.descent()) / 2
                            row.words.forEach { placed ->
                                val word = placed.word
                                if (recall != null && !word.marker && recall.isHidden(word.ref)) {
                                    val right = placed.x + linePaint.measureText(word.glyphs)
                                    drawHiddenWord(
                                        placed.x, row.top, right, row.top + layout.lineHeight,
                                        word.ref == nextHidden, palette
                                    )
                                } else {
                                    linePaint.color = if (word.marker) palette.gold.toArgb() else palette.ink.toArgb()
                                    canvas.nativeCanvas.drawText(word.glyphs, placed.x, baseline, linePaint)
                                    recall?.marks?.get(word.ref)?.let { mark ->
                                        val right = placed.x + linePaint.measureText(word.glyphs)
                                        drawWordMark(placed.x, row.top, right, row.top + layout.lineHeight, mark, palette)
                                    }
                                }
                            }
                        }
                        // Amiri's line metrics are far taller than these short lines, so center the drawn letters instead.
                        is MadaniLine.Heading -> drawSurahHeading(
                            canvas.nativeCanvas, surahTitles.getValue(line.surah), layout.edge, size.width - layout.edge,
                            center, layout.lineHeight, paint.textSize, amiri, palette
                        )
                        MadaniLine.Basmala -> drawBasmala(
                            canvas.nativeCanvas, quran.verses.getValue(1).first().text, size.width / 2, center,
                            layout.lineHeight, paint.textSize, size.width - layout.edge * 2, amiri, palette
                        )
                    }
                }
            }
        }
        PageReadingOverlay(readingNodes, page, quran, selectedAyah, recall, order, nextAyah, { word ->
            val bounds = layout.lines.firstNotNullOf { row -> row.words.firstOrNull { it.word == word } }.bounds
            showWord(word, placement[0]?.inWindow(bounds) ?: bounds)
        }, Modifier.matchParentSize())
    }
}

/** [bounds] in this layout's coordinates, moved into the window's. */
internal fun LayoutCoordinates.inWindow(bounds: Rect): Rect =
    Rect(localToWindow(bounds.topLeft), localToWindow(bounds.bottomRight))

internal fun drawInkCentered(canvas: android.graphics.Canvas, text: String, x: Float, centerY: Float, paint: Paint) {
    val bounds = android.graphics.Rect()
    paint.getTextBounds(text, 0, text.length, bounds)
    canvas.drawText(text, x, centerY - bounds.exactCenterY(), paint)
}

/**
 * Writes a cached copy of a QCF V4 page font with its CPAL colors adjusted for this reader, because Android has
 * no API to pick a palette or override a palette entry.
 *
 * - Palette entry [TajweedFrameColor] only paints thin boxes and ovals around small marks (tanween, small waw
 *   and ya, pause marks). They are absent from the printed mushaf and the V2 fonts, so the copy makes that
 *   entry transparent.
 * - The fonts paint base letters from palette 0, which is black. Palette 1 is the fonts' own dark-mode palette,
 *   so a dark copy points palette 0 at palette 1's colors, with the base letter color warmed to the dark ink.
 */
private fun tajweedFont(assets: AssetManager, fontPath: String, dark: Boolean, cacheDir: File): File =
    // The study view loads the same page for each of its ayat at once, so only one load writes a copy at a time.
    synchronized(TajweedCacheLock) {
        // Bump the folder version when the recoloring changes, so older cached copies are not reused.
        val folder = File(cacheDir, "tajweed-v2/${if (dark) "dark" else "light"}")
        val target = File(folder, fontPath.substringAfterLast('/'))
        if (target.isFile) return target
        File(cacheDir, "tajweed-dark").takeIf { it.exists() }?.deleteRecursively()
        val bytes = assets.open(fontPath).use { it.readBytes() }
        recolorTajweedFont(bytes, if (dark) DarkMushaf.ink.toArgb() else null)
        folder.mkdirs()
        val partial = File.createTempFile(target.name, ".part", folder)
        try {
            partial.writeBytes(bytes)
            check(partial.renameTo(target)) { "Could not cache $target" }
        } finally {
            partial.delete()
        }
        target
    }

private val TajweedCacheLock = Any()

/** CPAL entry the QCF V4 fonts use only for the outline boxes and ovals around small marks. */
internal const val TajweedFrameColor = 14

/**
 * Recolors a QCF V4 font in place: hides [TajweedFrameColor], and with [darkInk] (an ARGB color) makes palette 1
 * the default palette with [darkInk] as its base letter color.
 */
internal fun recolorTajweedFont(bytes: ByteArray, darkInk: Int?) {
    val font = ByteBuffer.wrap(bytes)
    val tables = font.getShort(4).toInt() and 0xFFFF
    val cpal = (0 until tables).map { 12 + it * 16 }
        .firstOrNull { font.getInt(it) == 0x4350414C } // 'CPAL'
        ?.let { font.getInt(it + 8) }
        ?: error("No color palette in the font")
    val entries = font.getShort(cpal + 2).toInt() and 0xFFFF
    val palettes = font.getShort(cpal + 4).toInt() and 0xFFFF
    val records = cpal + font.getInt(cpal + 8)
    // Color records are stored as blue, green, red, alpha.
    fun record(palette: Int, entry: Int) =
        records + ((font.getShort(cpal + 12 + palette * 2).toInt() and 0xFFFF) + entry) * 4
    if (darkInk != null) {
        check(palettes >= 2) { "No dark palette in the font" }
        val darkStart = font.getShort(cpal + 14)
        font.putShort(cpal + 12, darkStart)
        val base = record(0, 0)
        font.put(base, (darkInk and 0xFF).toByte())
        font.put(base + 1, (darkInk shr 8 and 0xFF).toByte())
        font.put(base + 2, (darkInk shr 16 and 0xFF).toByte())
        font.put(base + 3, 0xFF.toByte())
    }
    if (TajweedFrameColor < entries) font.put(record(0, TajweedFrameColor) + 3, 0)
}
