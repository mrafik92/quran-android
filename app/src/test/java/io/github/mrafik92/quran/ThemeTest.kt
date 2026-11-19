package io.github.mrafik92.quran

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ThemeTest {
    private val schemes = listOf(
        Triple(LightMushaf, appColorScheme(LightMushaf), lightColorScheme()),
        Triple(DarkMushaf, appColorScheme(DarkMushaf), darkColorScheme())
    )

    @Test
    fun surfacesMatchThePaper() {
        for ((palette, scheme) in schemes) {
            assertEquals(palette.paper, scheme.surface)
            assertEquals(palette.paper, scheme.background)
        }
    }

    @Test
    fun noRoleFallsBackToTheMaterialBaseline() {
        for ((_, scheme, baseline) in schemes) {
            val roles = roles(scheme)
            val defaults = roles(baseline)
            for ((name, color) in roles) {
                assertTrue("$name still uses the Material baseline", color != defaults.getValue(name))
            }
        }
    }

    @Test
    fun textRolesKeepAaContrastOnTheirSurfaces() {
        for ((palette, scheme) in schemes) {
            val surfaces = with(scheme) {
                listOf(
                    surface, surfaceVariant, surfaceBright, surfaceDim, surfaceContainerLowest, surfaceContainerLow,
                    surfaceContainer, surfaceContainerHigh, surfaceContainerHighest
                )
            }
            for (surface in surfaces) {
                for (text in listOf(scheme.onSurface, scheme.onSurfaceVariant, scheme.primary)) {
                    assertTrue("$text on $surface", contrastRatio(text, surface) >= 4.5f)
                }
            }
            // Gold labels sit on the page, sheets, menus and dialogs.
            with(scheme) { listOf(surface, surfaceContainerLow, surfaceContainer, surfaceContainerHigh) }.forEach {
                assertTrue("gold on $it", contrastRatio(palette.gold, it) >= 4.5f)
            }
            with(scheme) {
                val pairs = listOf(
                    onPrimary to primary, onPrimaryContainer to primaryContainer, onSecondary to secondary,
                    onSecondaryContainer to secondaryContainer, onTertiary to tertiary,
                    onTertiaryContainer to tertiaryContainer, inverseOnSurface to inverseSurface,
                    inversePrimary to inverseSurface
                )
                for ((text, background) in pairs) {
                    assertTrue("$text on $background", contrastRatio(text, background) >= 4.5f)
                }
                // Component boundaries such as text fields and segmented buttons need 3:1.
                for (background in listOf(surface, surfaceContainerHigh)) {
                    assertTrue(contrastRatio(outline, background) >= 3f)
                }
            }
        }
    }

    // Error roles and the scrim are left at the Material values.
    private fun roles(scheme: ColorScheme): Map<String, Color> = with(scheme) {
        mapOf(
            "primary" to primary, "onPrimary" to onPrimary, "primaryContainer" to primaryContainer,
            "onPrimaryContainer" to onPrimaryContainer, "inversePrimary" to inversePrimary,
            "secondary" to secondary, "onSecondary" to onSecondary, "secondaryContainer" to secondaryContainer,
            "onSecondaryContainer" to onSecondaryContainer, "tertiary" to tertiary, "onTertiary" to onTertiary,
            "tertiaryContainer" to tertiaryContainer, "onTertiaryContainer" to onTertiaryContainer,
            "background" to background, "onBackground" to onBackground, "surface" to surface,
            "onSurface" to onSurface, "surfaceVariant" to surfaceVariant, "onSurfaceVariant" to onSurfaceVariant,
            "inverseSurface" to inverseSurface, "inverseOnSurface" to inverseOnSurface, "outline" to outline,
            "outlineVariant" to outlineVariant, "surfaceBright" to surfaceBright, "surfaceDim" to surfaceDim,
            "surfaceContainerLowest" to surfaceContainerLowest, "surfaceContainerLow" to surfaceContainerLow,
            "surfaceContainer" to surfaceContainer, "surfaceContainerHigh" to surfaceContainerHigh,
            "surfaceContainerHighest" to surfaceContainerHighest
        )
    }

    private fun contrastRatio(first: Color, second: Color): Float {
        val a = first.luminance()
        val b = second.luminance()
        return (maxOf(a, b) + 0.05f) / (minOf(a, b) + 0.05f)
    }
}
