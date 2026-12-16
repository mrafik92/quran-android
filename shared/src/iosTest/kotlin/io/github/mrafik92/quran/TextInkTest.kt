package io.github.mrafik92.quran

import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.sp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TextInkTest {
    private val measurer = TextMeasurer(createFontFamilyResolver(), Density(1f), LayoutDirection.Ltr)

    private fun ink(text: String, size: Float) = rasterInkBounds(
        measurer.measure(text, TextStyle(fontSize = size.sp), softWrap = false, density = Density(1f)), size
    )

    @Test
    fun capitalsSitOnTheBaseline() {
        val bounds = ink("HH", 100f)
        // A sans-serif capital H stands about 70% of the size on the baseline, from just past the run's start.
        assertEquals(0f, bounds.bottom)
        assertTrue(bounds.top in -80f..-60f, "top ${bounds.top}")
        assertTrue(bounds.left in 0f..20f, "left ${bounds.left}")
        assertTrue(bounds.width in 100f..160f, "width ${bounds.width}")
    }

    @Test
    fun descendersReachBelowIt() {
        assertTrue(ink("gy", 100f).bottom > 10f)
    }

    @Test
    fun emptyTextHasNoInk() {
        assertEquals(0f, ink("", 100f).width)
    }
}
