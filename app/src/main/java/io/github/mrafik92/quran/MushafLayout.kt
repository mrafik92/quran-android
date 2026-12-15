package io.github.mrafik92.quran

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.unit.IntSize
import kotlin.math.min

// Where the mushaf's words go on a page, in large text and in the ayah view. Nothing here draws or depends on a
// platform: each layout is given a way to measure a word's advance width at a text size in pixels.

/** The advance width of a word's glyphs at a text size in pixels. */
internal typealias MeasureGlyphs = (glyphs: String, size: Float) -> Float

internal data class WordPosition(val word: MadaniWord, val x: Float, val bounds: Rect)
internal data class SelectionArea(val key: VerseKey, val bounds: Rect)
internal data class LinePosition(
    val line: MadaniLine,
    val top: Float,
    val words: List<WordPosition> = emptyList(),
    /** Below 1 only for a line too wide to fit at the page's text size. */
    val scale: Float = 1f
)
internal data class PageGeometry(
    val lines: List<LinePosition>,
    val selections: List<SelectionArea>,
    val lineHeight: Float,
    /** Blank space kept inside each side of the canvas beside full lines. */
    val edge: Float,
    /** The page font's text size in pixels. */
    val textSize: Float
)

internal fun layoutPage(lines: List<MadaniLine>, size: IntSize, measure: MeasureGlyphs): PageGeometry {
    val width = size.width.toFloat()
    // The text size is set by the width, so the 15 lines are spread over the height the page has, as in the
    // printed mushaf. A very tall window stops spreading them at about twice the text size.
    val lineHeight = min(size.height / 15f, width / 7.6f)
    val topInset = (size.height - lineHeight * lines.size) / 2f
    val edge = width * 0.005f
    val textWidth = width - edge * 2
    var textSize = min(lineHeight, width / 9.1f) * 0.86f
    fun naturalWidth(line: MadaniLine.Text) =
        line.words.sumOf { measure(it.glyphs, textSize).toDouble() }.toFloat() +
            (line.words.size - 1) * textSize * 0.085f
    // Size the page from a typical full line. The tajweed fonts have a few unusually wide lines, and fitting
    // the widest one would shrink every line on the page. Those lines are scaled down on their own below.
    val textLines = lines.filterIsInstance<MadaniLine.Text>()
    val typical = textLines.filterNot { it.centered }.map(::naturalWidth).sorted()
        .let { if (it.isEmpty()) textLines.maxOf(::naturalWidth) else it[it.size / 2] }
    textSize *= min(1f, textWidth / typical)
    val selections = mutableListOf<SelectionArea>()
    val positions = lines.mapIndexed { index, line ->
        val top = topInset + index * lineHeight
        if (line !is MadaniLine.Text) return@mapIndexed LinePosition(line, top)
        val scale = min(1f, textWidth / naturalWidth(line))
        val widths = line.words.map { measure(it.glyphs, textSize) * scale }
        val gap = if (line.centered || widths.size < 2) textSize * 0.095f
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
    return PageGeometry(positions, selections, lineHeight, edge, textSize)
}

/** Zoom range for large text, relative to the size that fits a full mushaf line across the screen. */
internal const val MinZoom = 1f
internal const val MaxZoom = 3f

internal sealed interface ZoomRow {
    val top: Float
    data class Words(override val top: Float, val words: List<WordPosition>) : ZoomRow
    data class Heading(override val top: Float, val surah: Int) : ZoomRow
    data class Basmala(override val top: Float) : ZoomRow
}

internal class ZoomLayout(
    val rows: List<ZoomRow>,
    val selections: List<SelectionArea>,
    val lineHeight: Float,
    val height: Float,
    /** The page font's text size in pixels. */
    val textSize: Float
)

/** The page's words reflowed across [width] at [zoom] times the page size, with titles and the basmala kept apart. */
internal fun layoutZoomed(lines: List<MadaniLine>, width: Float, zoom: Float, measure: MeasureGlyphs): ZoomLayout {
    // A full mushaf line is about 17 ems plus word gaps, so this matches the page size at zoom 1.
    val size = width / 18f * zoom.coerceIn(MinZoom, MaxZoom)
    val lineHeight = size * 1.4f
    val minGap = size * 0.25f
    val rows = mutableListOf<ZoomRow>()
    val selections = mutableListOf<SelectionArea>()
    // Start half a line down so marks above the first line are never clipped by the top edge.
    var top = lineHeight * 0.5f
    fun flow(words: List<MadaniWord>) {
        val widths = words.map { measure(it.glyphs, size) }
        val wrapped = mutableListOf<IntRange>()
        var start = 0
        var used = 0f
        widths.forEachIndexed { index, wordWidth ->
            if (index > start && used + minGap + wordWidth > width) {
                wrapped += start until index
                start = index
                used = wordWidth
            } else {
                used += if (index == start) wordWidth else minGap + wordWidth
            }
        }
        if (start < words.size) wrapped += start until words.size
        wrapped.forEachIndexed { lineNumber, range ->
            val sum = range.sumOf { widths[it].toDouble() }.toFloat()
            val count = range.count()
            // Justify full lines like the mushaf, but leave a paragraph's last line ragged.
            val justified = (width - sum) / (count - 1).coerceAtLeast(1)
            val gap = if (lineNumber < wrapped.lastIndex && count > 1) min(justified, size * 0.6f) else minGap
            var right = width
            val placed = range.map { index ->
                val left = right - widths[index]
                val word = words[index]
                val area = Rect(left - gap / 2, top, right + gap / 2, top + lineHeight)
                val prior = selections.lastOrNull()
                if (prior?.key == word.key && prior.bounds.top == top) {
                    selections[selections.lastIndex] = SelectionArea(word.key, Rect(area.left, top, prior.bounds.right, top + lineHeight))
                } else {
                    selections += SelectionArea(word.key, area)
                }
                right = left - gap
                WordPosition(word, left, area)
            }
            rows += ZoomRow.Words(top, placed)
            top += lineHeight
        }
    }
    val pending = mutableListOf<MadaniWord>()
    lines.forEach { line ->
        when (line) {
            is MadaniLine.Text -> pending += line.words
            is MadaniLine.Heading, MadaniLine.Basmala -> {
                if (pending.isNotEmpty()) flow(pending.toList()).also { pending.clear() }
                rows += if (line is MadaniLine.Heading) ZoomRow.Heading(top, line.surah) else ZoomRow.Basmala(top)
                top += lineHeight
            }
        }
    }
    if (pending.isNotEmpty()) flow(pending)
    // Extra room after the last line, so the final ayah can scroll clear of the page footer.
    return ZoomLayout(rows, selections, lineHeight, top + lineHeight * 1.5f, size)
}

/** A word of an ayah set on its own: [source] is the page whose font draws it. */
internal data class PlacedRun(val word: MadaniWord, val source: MadaniPage, val x: Float, val width: Float, val line: Int)

internal class AyahLayout(
    val runs: List<PlacedRun>,
    val lineHeight: Float,
    val height: Float,
    /** The text size of every run, in pixels. */
    val textSize: Float
)

/**
 * Picks the largest text size whose wrapped lines fit [width] and [height], down to [minimum], then wraps right to
 * left. [measure] gives a word's advance width in its own page's font.
 */
internal fun layoutAyah(
    words: List<Pair<MadaniWord, MadaniPage>>,
    width: Float,
    height: Float,
    preferredSize: Float,
    minimum: Float,
    measure: (word: MadaniWord, source: MadaniPage, size: Float) -> Float
): AyahLayout {
    val unitWidths = words.map { (word, source) -> measure(word, source, 100f) / 100f }
    fun wrap(size: Float): List<List<Int>> {
        val gap = size * 0.3f
        val lines = mutableListOf(mutableListOf<Int>())
        var used = 0f
        unitWidths.forEachIndexed { index, unit ->
            val wordWidth = unit * size
            val needed = if (lines.last().isEmpty()) wordWidth else used + gap + wordWidth
            if (lines.last().isNotEmpty() && needed > width) {
                lines += mutableListOf(index)
                used = wordWidth
            } else {
                lines.last() += index
                used = needed
            }
        }
        return lines
    }
    // Short ayat stop at about two comfortable lines' worth of height instead of filling the screen.
    val widthLimit = width / unitWidths.max()
    val minSize = minOf(minimum, widthLimit)
    var size = minOf(preferredSize, widthLimit)
    var lines = wrap(size)
    while (size > minSize && lines.size * size * 1.7f > height) {
        size = maxOf(minSize, size * 0.94f)
        lines = wrap(size)
    }
    val lineHeight = size * 1.7f
    val gap = size * 0.3f
    val totalHeight = lines.size * lineHeight
    val runs = lines.flatMapIndexed { lineNumber, line ->
        val lineWidth = line.sumOf { (unitWidths[it] * size).toDouble() }.toFloat() + gap * (line.size - 1)
        var right = (width + lineWidth) / 2
        line.map { index ->
            val (word, source) = words[index]
            val wordWidth = unitWidths[index] * size
            PlacedRun(word, source, right - wordWidth, wordWidth, lineNumber).also { right -= wordWidth + gap }
        }
    }
    return AyahLayout(runs, lineHeight, totalHeight, size)
}
