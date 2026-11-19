package io.github.mrafik92.quran

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertTrue
import org.junit.Test

class TajweedToggleTest {
    @Test
    fun toggleLettersKeepNonTextContrastInBothStatesAndThemes() {
        val themes = listOf(
            LightMushaf to listOf(ToggleRedLight, ToggleGreenLight),
            DarkMushaf to listOf(ToggleRedDark, ToggleGreenDark)
        )
        for ((palette, checkedLetters) in themes) {
            val container = appColorScheme(palette).secondaryContainer
            for (letter in checkedLetters) {
                assertTrue("$letter on $container", contrastRatio(letter, container) >= 3f)
            }
            // Unchecked, both letters are gold on the toolbar's paper.
            assertTrue("gold on ${palette.paper}", contrastRatio(palette.gold, palette.paper) >= 3f)
        }
    }

    private fun contrastRatio(first: Color, second: Color): Float {
        val a = first.luminance()
        val b = second.luminance()
        return (maxOf(a, b) + 0.05f) / (minOf(a, b) + 0.05f)
    }
}
