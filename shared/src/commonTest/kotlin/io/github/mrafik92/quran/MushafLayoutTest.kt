package io.github.mrafik92.quran

import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.IntSize
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.Test
import kotlin.math.min

class MushafLayoutTest {
    /** Each glyph is half an em wide. */
    private val measure: MeasureGlyphs = { glyphs, size -> glyphs.length * size * 0.5f }

    private fun words(ayah: Int, vararg lengths: Int) = lengths.mapIndexed { index, length ->
        MadaniWord(VerseKey(2, ayah), index + 1, "x".repeat(length), marker = false)
    }

    private val size = IntSize(1000, 1500)

    @Test
    fun linesShareTheHeightUpToTheWidthLimit() {
        val lines = List(15) { MadaniLine.Text(words(it + 1, 4, 4, 4, 4), centered = false) }

        val page = layoutPage(lines, size, measure)

        assertEquals(min(1500 / 15f, 1000 / 7.6f), page.lineHeight, 0.001f)
        assertEquals(page.lineHeight, page.lines[1].top - page.lines[0].top, 0.001f)
    }

    @Test
    fun fullLinesAreJustifiedRightToLeftBetweenTheEdges() {
        val lines = listOf(MadaniLine.Text(words(1, 5, 3, 6, 2, 4, 5, 3, 4), centered = false))

        val page = layoutPage(lines, size, measure)
        val row = page.lines.single()
        val placed = row.words
        fun width(word: WordPosition) = measure(word.word.glyphs, page.textSize) * row.scale

        assertEquals(1f, row.scale, 0.001f)
        assertEquals(1000f - page.edge, placed.first().x + width(placed.first()), 0.01f)
        assertEquals(page.edge, placed.last().x, 0.01f)
        // Reading order runs right to left with equal gaps.
        val gaps = placed.zipWithNext { right, left -> right.x - (left.x + width(left)) }
        gaps.forEach { assertEquals(gaps.first(), it, 0.01f) }
        assertTrue(placed.zipWithNext().all { (right, left) -> left.x < right.x })
    }

    @Test
    fun centeredLinesKeepNarrowGapsAroundTheMiddle() {
        val lines = listOf(
            MadaniLine.Text(words(1, 5, 3, 6, 2, 4, 5, 3, 4), centered = false),
            MadaniLine.Text(words(2, 3, 2), centered = true)
        )

        val page = layoutPage(lines, size, measure)
        val placed = page.lines[1].words

        val right = placed.first().x + measure(placed.first().word.glyphs, page.textSize)
        val gap = right - measure(placed.first().word.glyphs, page.textSize) - (placed[1].x + measure(placed[1].word.glyphs, page.textSize))
        assertEquals(page.textSize * 0.095f, gap, 0.01f)
        assertEquals(500f, (placed.last().x + right) / 2, 0.01f)
    }

    @Test
    fun anAyahOnALineIsOneSelectionReachingHalfwayIntoTheGaps() {
        val lines = listOf(MadaniLine.Text(words(1, 5, 3) + words(2, 6, 2, 4), centered = false))

        val page = layoutPage(lines, size, measure)

        assertEquals(listOf(VerseKey(2, 1), VerseKey(2, 2)), page.selections.map { it.key })
        val (first, second) = page.selections
        assertEquals(first.bounds.left, second.bounds.right, 0.01f)
        assertEquals(1000f - page.edge, first.bounds.right, 0.01f)
        assertEquals(page.edge, second.bounds.left, 0.01f)
    }

    @Test
    fun aLineWiderThanThePageIsScaledDownOnItsOwn() {
        val typical = List(4) { MadaniLine.Text(words(it + 1, 4, 4, 4, 4, 4, 4, 4, 4), centered = false) }
        val wide = MadaniLine.Text(words(5, 9, 9, 9, 9, 9, 9, 9, 9), centered = false)

        val page = layoutPage(typical + wide, size, measure)

        assertEquals(1f, page.lines[0].scale, 0.001f)
        assertTrue(page.lines[4].scale < 0.9f)
        val last = page.lines[4].words.last()
        assertTrue(last.x >= page.edge - 0.01f)
    }

    @Test
    fun largeTextWrapsWordsAndKeepsTitlesOnTheirOwnLines() {
        val lines = listOf(MadaniLine.Heading(2), MadaniLine.Basmala, MadaniLine.Text(words(1, 4, 4, 4, 4, 4, 4), centered = false))

        val layout = layoutZoomed(lines, 1000f, 2f, measure)

        assertTrue(layout.rows[0] is ZoomRow.Heading)
        assertTrue(layout.rows[1] is ZoomRow.Basmala)
        val wrapped = layout.rows.filterIsInstance<ZoomRow.Words>()
        assertTrue(wrapped.size > 1)
        wrapped.flatMap { it.words }.forEach { assertTrue(it.x >= -0.01f) }
    }

    @Test
    fun anAyahShrinksUntilItsLinesFit() {
        val page = MadaniPage(emptyList(), PageFont(FontFamily.Default, -1.2f, 0.6f), tajweed = false)
        val ayah = words(1, 4, 4, 4, 4, 4, 4, 4, 4).map { it to page }

        val layout = layoutAyah(ayah, 1000f, 300f, 200f, 20f) { word, _, size -> measure(word.glyphs, size) }

        assertTrue(layout.textSize < 200f)
        assertTrue(layout.height <= 300f || layout.textSize == 20f)
        layout.runs.forEach { assertTrue(it.x >= -0.01f && it.x + it.width <= 1000.01f) }
    }

    @Test
    fun recentCacheDropsTheLeastRecentlyUsed() {
        val cache = RecentCache<String, Int>(2)
        cache.put("a", 1)
        cache.put("b", 2)
        cache["a"]
        cache.put("c", 3)

        assertEquals(1, cache["a"])
        assertNull(cache["b"])
        assertEquals(3, cache["c"])
    }

    @Test
    fun pageFontReadsItsLineMetricsFromHheaOverTheEm() {
        val head = 12 + 2 * 16
        val hhea = head + 54
        val bytes = ByteArray(hhea + 36)
        bytes.putInt(0, 0x00010000)
        bytes.putShort(4, 2)
        bytes.putInt(12, 0x68656164) // 'head'
        bytes.putInt(20, head)
        bytes.putInt(28, 0x68686561) // 'hhea'
        bytes.putInt(36, hhea)
        bytes.putShort(head + 18, 2500)
        bytes.putShort(hhea + 4, 3000)
        bytes.putShort(hhea + 6, -1500)

        val font = PageFont.of(FontFamily.Default, bytes)

        assertEquals(-1.2f, font.ascent)
        assertEquals(0.6f, font.descent)
        assertEquals(50f + 0.3f * 100f, font.centeredBaseline(100f, 50f), 0.0001f)
    }

    /** Writes [value] big-endian at [index], as a font stores it. */
    private fun ByteArray.putInt(index: Int, value: Int) {
        for (i in 0 until 4) this[index + i] = (value shr (24 - 8 * i)).toByte()
    }

    private fun ByteArray.putShort(index: Int, value: Int) {
        this[index] = (value shr 8).toByte()
        this[index + 1] = value.toByte()
    }
}
