package io.github.mrafik92.quran

import android.content.res.AssetManager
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
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFontFamilyResolver
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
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

/**
 * A page's QCF font: [family] for Compose, and its [ascent] (negative) and [descent] per em from the font's own
 * tables, the line metrics the page centers each line of words on.
 */
internal class PageFont(val family: FontFamily, val ascent: Float, val descent: Float) {
    /**
     * The baseline that centers the font's line on [centerY] at [size] pixels, halfway between its ascent and
     * descent. The arithmetic follows how Skia scales a font's metrics, so lines land on the same pixels.
     */
    fun centeredBaseline(size: Float, centerY: Float): Float = centerY - (ascent * size + descent * size) / 2

    companion object {
        /** The font in [bytes], read for its line metrics: the `hhea` ascender and descender over the `head` em. */
        fun of(family: FontFamily, bytes: ByteArray): PageFont {
            fun u16(at: Int) = (bytes[at].toInt() and 0xFF) shl 8 or (bytes[at + 1].toInt() and 0xFF)
            fun s16(at: Int) = u16(at).toShort().toInt()
            fun u32(at: Int) = u16(at) shl 16 or u16(at + 2)
            fun table(tag: String) = (0 until u16(4)).map { 12 + it * 16 }
                .firstOrNull { record -> tag.indices.all { bytes[record + it] == tag[it].code.toByte() } }
                ?.let { u32(it + 8) }
                ?: error("No $tag table in the font")
            val em = u16(table("head") + 18).toFloat()
            val hhea = table("hhea")
            return PageFont(family, -s16(hhea + 4).toFloat() / em, -s16(hhea + 6).toFloat() / em)
        }
    }
}

/** A page's lines and the page's own QCF font, [font], which is the tajweed copy when [tajweed]. */
internal data class MadaniPage(val lines: List<MadaniLine>, val font: PageFont, val tajweed: Boolean) {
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
                    val file = tajweedFont(assets, fontPath, dark, cacheDir)
                    PageFont.of(FontFamily(Font(file)), file.readBytes())
                } else {
                    PageFont.of(FontFamily(Font(fontPath, assets)), assets.open(fontPath).use { it.readBytes() })
                },
                tajweed = fontPath.contains("/tajweed/")
            )
        }
    }
}

/** The glyphs of every word on the page, in reading order. */
internal fun MadaniPage.glyphs(): List<String> = lines.flatMap { (it as? MadaniLine.Text)?.words.orEmpty() }.map { it.glyphs }

// The study view shows several ayat from each page, so recently read pages are kept instead of parsed per ayah.
private val recentPages = RecentCache<String, MadaniPage>(8)

@Composable
internal fun rememberMadaniPage(page: Int, tajweed: Boolean): MadaniPage? {
    val context = LocalContext.current
    val assets = context.assets
    val fonts = LocalFontFamilyResolver.current
    val dark = LocalMushafPalette.current.dark
    val cacheKey = "$page:$tajweed:$dark"
    return key(page, tajweed, dark, assets) {
        produceState(recentPages[cacheKey]) {
            value = value ?: withContext(Dispatchers.IO) {
                MadaniPage.read(assets, page, tajweed, dark, context.cacheDir)?.also { madani ->
                    // Load the font file here, off the main thread, rather than when the page is first drawn.
                    fonts.preload(madani.font.family)
                    recentPages.put(cacheKey, madani)
                }
            }
        }.value
    }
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
    val nextAyah by rememberUpdatedState(onAyah)
    val showWord by rememberUpdatedState(onWord)
    val practice by rememberUpdatedState(recall)
    val order = remember(page) { page.recallOrder() }
    val nextHidden = recall?.nextHidden(order)
    val palette = LocalMushafPalette.current
    val glyphs = rememberGlyphText(page.font.family, remember(page) { page.glyphs() })
    val amiri = rememberGlyphText(QuranCalligraphy)
    val geometry = remember(page, measured, glyphs) {
        if (measured != IntSize.Zero) layoutPage(page.lines, measured, glyphs::width) else null
    }
    Box(modifier.onSizeChanged { measured = it }) {
        val layout = geometry ?: return@Box
        val bands = remember(layout, measured.width) {
            fullWidthHighlightBands(layout.selections, measured.width.toFloat())
        }
        val highlight = rememberAyahHighlight(bands, selectedAyah)
        val surahTitles = page.lines.filterIsInstance<MadaniLine.Heading>().associate { heading ->
            heading.surah to stringResource(Res.string.surah_title, quran.surahs[heading.surah - 1].arabic)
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
            // Keep the practice cue in the margin opposite the hizb markers.
            drawMushafHighlights(
                bands, highlight.value, shadedPassages, palette, cueOnRight = !outerMarginRight, fill = recall == null
            )
            if (pressedWord != null) {
                layout.lines.firstNotNullOfOrNull { row ->
                    row.words.firstOrNull { it.word == pressedWord }?.let { row to it }
                }?.let { (row, placed) ->
                    val width = glyphs.width(placed.word.glyphs, layout.textSize) * row.scale
                    drawPressedWord(placed.x, row.top, placed.x + width, row.top + layout.lineHeight, palette)
                }
            }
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
                    drawHizbMark(amiri, marginX, row.top + layout.lineHeight / 2, markSize, palette.gold)
                }
            layout.lines.forEach { row ->
                val center = row.top + layout.lineHeight / 2
                when (val line = row.line) {
                    is MadaniLine.Text -> {
                        // A line too wide for the page is drawn scaled down, rather than laid out again at
                        // its own size, which would lay out every word on the page again for one line.
                        val textSize = layout.textSize
                        val baseline = page.font.centeredBaseline(textSize * row.scale, center)
                        row.words.forEach { placed ->
                            val word = placed.word
                            if (recall != null && !word.marker && recall.isHidden(word.ref)) {
                                val right = placed.x + glyphs.width(word.glyphs, textSize) * row.scale
                                drawHiddenWord(
                                    placed.x, row.top, right, row.top + layout.lineHeight,
                                    word.ref == nextHidden, palette
                                )
                            } else {
                                glyphs.draw(
                                    this, word.glyphs, textSize, placed.x, baseline,
                                    if (word.marker) palette.gold else palette.ink, row.scale
                                )
                                recall?.marks?.get(word.ref)?.let { mark ->
                                    val right = placed.x + glyphs.width(word.glyphs, textSize) * row.scale
                                    drawWordMark(placed.x, row.top, right, row.top + layout.lineHeight, mark, palette)
                                }
                            }
                        }
                    }
                    // Amiri's line metrics are far taller than these short lines, so center the drawn letters instead.
                    is MadaniLine.Heading -> drawSurahHeading(
                        amiri, surahTitles.getValue(line.surah), layout.edge, size.width - layout.edge,
                        center, layout.lineHeight, layout.textSize, palette
                    )
                    MadaniLine.Basmala -> drawBasmala(
                        amiri, quran.verses.getValue(1).first().text, size.width / 2, center,
                        layout.lineHeight, layout.textSize, size.width - layout.edge * 2, palette
                    )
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
