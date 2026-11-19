package io.github.mrafik92.quran

import androidx.compose.ui.geometry.Rect
import org.junit.Assert.assertEquals
import org.junit.Test

class MushafHighlightTest {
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
}
