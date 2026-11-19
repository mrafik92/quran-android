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
    val selectionCue: Color,
    val passage: Color,
    val dark: Boolean
)

internal val LightMushaf = MushafPalette(
    paper = Color(0xFFFBF6ED),
    ink = Color(0xFF211A13),
    gold = Color(0xFF795D34),
    selection = Color(0xFFE7F1E8),
    selectionCue = Color(0xFF285941),
    passage = Color(0xFFEEE2D0),
    dark = false
)

// Brown-black paper, parchment ink, and a low-luminance selection fill for the tajweed colors.
internal val DarkMushaf = MushafPalette(
    paper = Color(0xFF15130F),
    ink = Color(0xFFE6DDCB),
    gold = Color(0xFFCFAE6E),
    selection = Color(0xFF18221C),
    selectionCue = Color(0xFF9ED0AE),
    passage = Color(0xFF2C2117),
    dark = true
)

internal val LocalMushafPalette = staticCompositionLocalOf { LightMushaf }

internal val MushafPaper: Color @Composable @ReadOnlyComposable get() = LocalMushafPalette.current.paper
internal val MushafInk: Color @Composable @ReadOnlyComposable get() = LocalMushafPalette.current.ink
internal val MushafGold: Color @Composable @ReadOnlyComposable get() = LocalMushafPalette.current.gold
internal val MushafPassage: Color @Composable @ReadOnlyComposable get() = LocalMushafPalette.current.passage

// Every role is set from the paper palette so no Material baseline lavender or gray-purple shows through.
internal fun appColorScheme(palette: MushafPalette): ColorScheme = if (palette.dark) {
    darkColorScheme(
        primary = Color(0xFF9ED0AE),
        onPrimary = Color(0xFF0E2A1B),
        primaryContainer = Color(0xFF1F4430),
        onPrimaryContainer = Color(0xFFC7E7D0),
        inversePrimary = Color(0xFF285941),
        secondary = palette.gold,
        onSecondary = Color(0xFF2E2210),
        secondaryContainer = Color(0xFF3B3226),
        onSecondaryContainer = Color(0xFFEADFCB),
        tertiary = Color(0xFFE5B9A2),
        onTertiary = Color(0xFF45291A),
        tertiaryContainer = Color(0xFF5E3F2E),
        onTertiaryContainer = Color(0xFFFADCCB),
        background = palette.paper,
        onBackground = palette.ink,
        surface = palette.paper,
        onSurface = palette.ink,
        surfaceVariant = Color(0xFF312B23),
        onSurfaceVariant = Color(0xFFC9BFAE),
        inverseSurface = palette.ink,
        inverseOnSurface = Color(0xFF2A251E),
        outline = Color(0xFF8C8170),
        outlineVariant = Color(0xFF3A342B),
        surfaceBright = Color(0xFF3A342C),
        surfaceDim = palette.paper,
        surfaceContainerLowest = Color(0xFF100E0B),
        surfaceContainerLow = Color(0xFF1B1814),
        surfaceContainer = Color(0xFF211D18),
        surfaceContainerHigh = Color(0xFF29241E),
        surfaceContainerHighest = Color(0xFF312B23)
    )
} else {
    lightColorScheme(
        primary = Color(0xFF285941),
        onPrimary = Color(0xFFFFFDF8),
        primaryContainer = Color(0xFFC7E7D0),
        onPrimaryContainer = Color(0xFF0E2A1B),
        inversePrimary = Color(0xFF9ED0AE),
        secondary = palette.gold,
        onSecondary = Color(0xFFFFFDF8),
        secondaryContainer = Color(0xFFEADBC0),
        onSecondaryContainer = palette.ink,
        tertiary = Color(0xFF7A4E3A),
        onTertiary = Color(0xFFFFFDF8),
        tertiaryContainer = Color(0xFFF5DCCD),
        onTertiaryContainer = Color(0xFF2E150A),
        background = palette.paper,
        onBackground = palette.ink,
        surface = palette.paper,
        onSurface = palette.ink,
        surfaceVariant = Color(0xFFEDE3D1),
        onSurfaceVariant = Color(0xFF584C3E),
        inverseSurface = Color(0xFF362F27),
        inverseOnSurface = Color(0xFFF8EFE2),
        outline = Color(0xFF857766),
        outlineVariant = Color(0xFFD8CCB8),
        surfaceBright = Color(0xFFFFFDF8),
        surfaceDim = Color(0xFFE3D9C7),
        surfaceContainerLowest = Color(0xFFFFFDF8),
        surfaceContainerLow = Color(0xFFF8F2E6),
        surfaceContainer = Color(0xFFF3EBDC),
        surfaceContainerHigh = Color(0xFFEFE5D2),
        surfaceContainerHighest = Color(0xFFEADFC9)
    )
}
