package io.github.mrafik92.quran

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MushafHighlightTest {
    @Test
    fun cueContrastsWithAllPageBackgroundsAndFillPreservesTextContrast() {
        for (palette in listOf(LightMushaf, DarkMushaf)) {
            val backgrounds = listOf(palette.paper, palette.passage, palette.selection)
            assertTrue(backgrounds.all { contrastRatio(palette.selectionCue, it) >= 3f })
            // This is the maximum contrast loss for any opaque color drawn on the selection fill.
            assertTrue(1f - 1f / contrastRatio(palette.paper, palette.selection) <= 0.15f)
        }
    }

    private fun contrastRatio(first: Color, second: Color): Float {
        val a = first.luminance()
        val b = second.luminance()
        return (maxOf(a, b) + 0.05f) / (minOf(a, b) + 0.05f)
    }

    @Test
    fun morphSplitsSingleLineToMatchTwoLineDestination() {
        val start = Rect(30f, 0f, 100f, 20f)
        val end = listOf(Rect(0f, 20f, 50f, 40f), Rect(70f, 40f, 100f, 60f))

        val strips = pairHighlightBands(listOf(start), end)

        assertEquals(listOf(Rect(30f, 0f, 100f, 10f), Rect(30f, 10f, 100f, 20f)), strips.map { it.at(0f) })
        assertEquals(end, strips.map { it.at(1f) })
        assertEquals(strips[0].at(0.5f).bottom, strips[1].at(0.5f).top)
        assertEquals(Rect(15f, 10f, 75f, 25f), strips[0].at(0.5f))
    }

    @Test
    fun fallbackAyatSplitAtLineBreaksAndMeetBetweenNeighbours() {
        // "AAA BBBBBBBB CCC" wrapped after the eighth character; each character is 10 wide, laid out right to left.
        val ayat = listOf(
            AyahRange(VerseKey(2, 284), 0, 3),
            AyahRange(VerseKey(2, 285), 4, 12),
            AyahRange(VerseKey(2, 286), 13, 16)
        )
        val lines = listOf(0..7, 8..15)
        val areas = ayahLineAreas(ayat, lines) { line, start, end ->
            val lineStart = lines[line].first
            Rect(100f - (end - lineStart) * 10f, line * 20f, 100f - (start - lineStart) * 10f, line * 20f + 20f)
        }

        val bands = fullWidthHighlightBands(joinAdjacentAreas(areas), 100f)

        assertEquals(listOf(284, 285, 285, 286), bands.map { it.key.ayah })
        assertEquals(
            listOf(Rect(65f, 0f, 100f, 20f), Rect(0f, 0f, 65f, 20f), Rect(55f, 20f, 100f, 40f), Rect(0f, 20f, 55f, 40f)),
            bands.map { it.bounds }
        )
        // Shading of neighbouring ayat leaves no gap, and no band reaches into another line.
        assertEquals(bands[0].bounds.left, bands[1].bounds.right)
        assertEquals(bands[2].bounds.left, bands[3].bounds.right)
        assertEquals(bands[1].bounds.bottom, bands[2].bounds.top)
    }
}
