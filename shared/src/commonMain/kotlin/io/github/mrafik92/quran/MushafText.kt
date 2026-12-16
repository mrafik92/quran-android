package io.github.mrafik92.quran

import androidx.compose.runtime.Composable
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import kotlin.math.ceil

/**
 * A least recently used cache of at most [maxSize] entries, safe to share between threads. It keeps the
 * semantics of Android's `LruCache` that the page and font caches rely on, without depending on Android. The lock
 * is atomicfu's, which is the JVM's monitor on Android and a mutex on Apple platforms.
 */
class RecentCache<K : Any, V : Any>(private val maxSize: Int) {
    private val entries = LinkedHashMap<K, V>()
    private val lock = SynchronizedObject()

    operator fun get(key: K): V? = synchronized(lock) {
        entries.remove(key)?.also { entries[key] = it }
    }

    fun put(key: K, value: V): Unit = synchronized(lock) {
        entries.remove(key)
        entries[key] = value
        while (entries.size > maxSize) entries.remove(entries.keys.first())
    }

    fun getOrPut(key: K, create: () -> V): V = get(key) ?: create().also { put(key, it) }
}

/**
 * Lays out and draws short runs of text in [font] at sizes given in pixels, the way the mushaf draws its words,
 * titles and marks, with Compose's text measurer.
 *
 * Sizes are pixels, so a page lays out the same whatever the system font scale. A page has well over a hundred
 * words, and laying each out on its own is slow enough to drop frames when a page comes into view or large text
 * is pinched. So the [words] a page will ask for are laid out together, one to a line of a few paragraphs, and
 * each is drawn from its own line, clipped to it. Any other text is laid out on its own. Laid out text is kept for
 * reuse.
 */
class GlyphText(
    private val measurer: TextMeasurer,
    private val font: FontFamily,
    density: Float,
    /** The platform's own glyph bounds, or null to find them by drawing the text, see [rasterInkBounds]. */
    private val measureInk: InkBounds?,
    words: List<String> = emptyList()
) {
    // A font scale of 1 makes a size in sp exactly its size in pixels divided by the density.
    private val pixels = Density(density, 1f)
    private val words = words.distinct()
    private val slots = this.words.withIndex().associate { (slot, word) -> word to slot }
    private val together = RecentCache<Float, Together>(8)
    private val alone = RecentCache<Pair<String, Float>, TextLayoutResult>(64)
    private val ink = RecentCache<Pair<String, Float>, Rect>(64)

    /** The words laid out together at one size, a few to a paragraph, with each word's advance read once. */
    private class Together(val paragraphs: List<TextLayoutResult>) {
        val advances = FloatArray(paragraphs.sumOf { it.lineCount }).also { advances ->
            paragraphs.forEachIndexed { index, layout ->
                repeat(layout.lineCount) { advances[index * WordsPerParagraph + it] = layout.getLineRight(it) - layout.getLineLeft(it) }
            }
        }
    }

    private fun together(size: Float) = together.getOrPut(size) {
        Together(words.chunked(WordsPerParagraph) { measure(it.joinToString("\n"), size, spaced = true) })
    }

    private fun alone(text: String, size: Float) = alone.getOrPut(text to size) { measure(text, size, spaced = false) }

    private fun measure(text: String, size: Float, spaced: Boolean): TextLayoutResult = measurer.measure(
        text,
        TextStyle(
            fontFamily = font,
            fontSize = (size / pixels.density).sp,
            // Left-to-right paragraphs aligned left start each line at 0, so a run is drawn exactly at its x.
            textAlign = TextAlign.Left,
            textDirection = TextDirection.Ltr,
            // Lines far apart, so a word drawn clipped to its own band never shows a neighbour's marks.
            lineHeight = if (spaced) LineSpacing.em else TextUnit.Unspecified,
            lineHeightStyle = if (spaced) LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None) else null
        ),
        overflow = TextOverflow.Visible,
        softWrap = false,
        density = pixels,
        skipCache = true
    )

    /** The advance width of [text] at [size] pixels. */
    fun advance(text: String, size: Float): Float {
        slots[text]?.let { return together(size).advances[it] }
        return alone(text, size).let { it.getLineRight(0) - it.getLineLeft(0) }
    }

    /** The width the text measurer gives [text] at [size] pixels: its advance rounded up to a whole pixel. */
    fun width(text: String, size: Float): Float = ceil(advance(text, size))

    /**
     * Draws [text] at [size] pixels with its left edge at [x] and its baseline at [baseline], like `Canvas.drawText`,
     * and [scale]d about that point.
     */
    fun draw(scope: DrawScope, text: String, size: Float, x: Float, baseline: Float, color: Color, scale: Float = 1f) {
        if (scale != 1f) {
            scope.scale(scale, scale, Offset(x, baseline)) { draw(this, text, size, x, baseline, color) }
            return
        }
        val slot = slots[text]
        val layout = if (slot == null) alone(text, size) else together(size).paragraphs[slot / WordsPerParagraph]
        val line = if (slot == null) 0 else slot % WordsPerParagraph
        val topLeft = Offset(x - layout.getLineLeft(line), baseline - layout.getLineBaseline(line))
        if (layout.lineCount == 1) {
            scope.drawText(layout, color, topLeft)
        } else {
            // Wide enough for any mark around the word, and for ink that reaches past the canvas, which the
            // canvas does not clip.
            val band = size * LineSpacing * 0.4f
            val right = x + layout.getLineRight(line) - layout.getLineLeft(line)
            scope.clipRect(x - band, baseline - band, right + band, baseline + band) { drawText(layout, color, topLeft) }
        }
    }

    /**
     * The bounds of the ink [text] puts down at [size] pixels, relative to its start on the baseline and rounded
     * out to whole pixels, as `Paint.getTextBounds` gives them.
     */
    fun inkBounds(text: String, size: Float): Rect =
        ink.getOrPut(text to size) { measureInk?.invoke(text, size) ?: rasterInkBounds(alone(text, size), size) }
}

/** Line height, in ems, of the paragraphs that hold a page's words. */
private const val LineSpacing = 8f

/**
 * Words laid out to a paragraph. Drawing a word draws its whole paragraph, clipped to the word, because Compose
 * draws every line of a paragraph whatever the clip, while each paragraph costs a fixed amount to lay out.
 */
private const val WordsPerParagraph = 8

/**
 * Glyph text in [font], laying out the [words] of a page or an ayah together with [resolver]. Recently shown pages
 * keep theirs, so turning back to a page does not lay its words out again.
 */
@Composable
fun rememberGlyphText(
    font: FontFamily,
    words: List<String> = emptyList(),
    resolver: FontFamily.Resolver = LocalFontFamilyResolver.current
): GlyphText {
    val densityScope = LocalDensity.current
    val direction = LocalLayoutDirection.current
    val measurer = remember(resolver, densityScope, direction) { TextMeasurer(resolver, densityScope, direction, cacheSize = 0) }
    val density = densityScope.density
    val ink = rememberPlatformInkBounds(font)
    return remember(measurer, font, density, ink, words) {
        recentGlyphText.getOrPut(Triple(font, density, words)) { GlyphText(measurer, font, density, ink, words) }
    }
}

/** Glyph text in a page's [font], laid out with the font's own resolver. */
@Composable
fun rememberGlyphText(font: PageFont, words: List<String> = emptyList()): GlyphText =
    rememberGlyphText(font.family, words, font.layoutResolver)

private val recentGlyphText = RecentCache<Triple<FontFamily, Float, List<String>>, GlyphText>(8)

/** Draws [text] centred on [x] by its advance and on [centerY] by its ink, like a centred `Paint`. */
fun DrawScope.drawInkCentered(glyphs: GlyphText, text: String, size: Float, x: Float, centerY: Float, color: Color) {
    glyphs.draw(this, text, size, x - glyphs.advance(text, size) / 2, centerY - glyphs.inkBounds(text, size).center.y, color)
}
