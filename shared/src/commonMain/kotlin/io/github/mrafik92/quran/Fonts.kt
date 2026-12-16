package io.github.mrafik92.quran

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.runtime.Composable
import androidx.compose.ui.text.font.FontFamily
import org.jetbrains.compose.resources.Font

/**
 * Mushaf calligraphy for Quran text drawn without the local QPC page fonts: the fallback page, the study view,
 * the ayah sheet, search results and the word card.
 */
val QuranCalligraphy: FontFamily
    @Composable get() = FontFamily(Font(Res.font.amiri_quran))

/** Amiri Quran stacks marks well above and below the letters, so its lines need this much height per em. */
const val QuranLineHeight = 1.9f

/**
 * The one face for interface Arabic: headings, the index, the opening title, dialogs, sheets and the player.
 * On Android it is the system's Arabic UI family, Noto Naskh Arabic UI, so the app matches the rest of the device
 * and Latin text is unchanged. iOS has no such face, so the app brings the same one.
 */
expect val InterfaceFont: FontFamily

private fun TextStyle.inInterfaceFont() = copy(fontFamily = InterfaceFont)

val AppTypography: Typography = Typography().run {
    Typography(
        displayLarge = displayLarge.inInterfaceFont(),
        displayMedium = displayMedium.inInterfaceFont(),
        displaySmall = displaySmall.inInterfaceFont(),
        headlineLarge = headlineLarge.inInterfaceFont(),
        headlineMedium = headlineMedium.inInterfaceFont(),
        headlineSmall = headlineSmall.inInterfaceFont(),
        titleLarge = titleLarge.inInterfaceFont(),
        titleMedium = titleMedium.inInterfaceFont(),
        titleSmall = titleSmall.inInterfaceFont(),
        bodyLarge = bodyLarge.inInterfaceFont(),
        bodyMedium = bodyMedium.inInterfaceFont(),
        bodySmall = bodySmall.inInterfaceFont(),
        labelLarge = labelLarge.inInterfaceFont(),
        labelMedium = labelMedium.inInterfaceFont(),
        labelSmall = labelSmall.inInterfaceFont()
    )
}
