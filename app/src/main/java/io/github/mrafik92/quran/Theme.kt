package io.github.mrafik92.quran

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/** Colors for the mushaf page itself. The app's Material scheme is built from the same values. */
internal data class MushafPalette(
    val paper: Color,
    val ink: Color,
    val gold: Color,
    val selection: Color,
    val passage: Color,
    val dark: Boolean
)

internal val LightMushaf = MushafPalette(
    paper = Color(0xFFFBF6ED),
    ink = Color(0xFF211A13),
    gold = Color(0xFF795D34),
    selection = Color(0xFFE4D0A9),
    passage = Color(0xFFF0E5D6),
    dark = false
)

// A warm night page: brown-black paper rather than pure black, parchment ink, muted gold ornaments,
// and a deep amber highlight that keeps tajweed colors readable on top of it.
internal val DarkMushaf = MushafPalette(
    paper = Color(0xFF15130F),
    ink = Color(0xFFE6DDCB),
    gold = Color(0xFFCFAE6E),
    selection = Color(0xFF4B3D24),
    passage = Color(0xFF221E17),
    dark = true
)

internal val LocalMushafPalette = staticCompositionLocalOf { LightMushaf }

internal val MushafPaper: Color @Composable @ReadOnlyComposable get() = LocalMushafPalette.current.paper
internal val MushafInk: Color @Composable @ReadOnlyComposable get() = LocalMushafPalette.current.ink
internal val MushafGold: Color @Composable @ReadOnlyComposable get() = LocalMushafPalette.current.gold
internal val MushafSelection: Color @Composable @ReadOnlyComposable get() = LocalMushafPalette.current.selection
internal val MushafPassage: Color @Composable @ReadOnlyComposable get() = LocalMushafPalette.current.passage

internal fun appColorScheme(palette: MushafPalette): ColorScheme = if (palette.dark) {
    darkColorScheme(
        primary = Color(0xFF9ED0AE),
        onPrimary = Color(0xFF0E2A1B),
        secondaryContainer = Color(0xFF3B3226),
        onSecondaryContainer = Color(0xFFEADFCB),
        surface = palette.paper,
        onSurface = palette.ink,
        onSurfaceVariant = Color(0xFFC9BFAE),
        background = palette.paper,
        onBackground = palette.ink,
        outline = Color(0xFF8C8170),
        outlineVariant = Color(0xFF3A342B),
        surfaceContainerLowest = Color(0xFF100E0B),
        surfaceContainerLow = Color(0xFF1B1814),
        surfaceContainer = Color(0xFF211D18),
        surfaceContainerHigh = Color(0xFF29241E),
        surfaceContainerHighest = Color(0xFF312B23)
    )
} else {
    lightColorScheme(
        primary = Color(0xFF285941),
        secondaryContainer = Color(0xFFEADBC0),
        onSecondaryContainer = palette.ink,
        surface = Color(0xFFFBF9F1),
        onSurface = palette.ink,
        background = Color(0xFFFBF9F1),
        onBackground = palette.ink,
        surfaceContainerLowest = Color(0xFFFFFDF8),
        surfaceContainerLow = Color(0xFFF8F2E6),
        surfaceContainer = Color(0xFFF3EBDC),
        surfaceContainerHigh = Color(0xFFEFE5D2),
        surfaceContainerHighest = Color(0xFFEADFC9)
    )
}
