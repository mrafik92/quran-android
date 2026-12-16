package io.github.mrafik92.quran

import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.platform.Font

/**
 * Android's interface faces from the app bundle: Roboto's Latin with Noto Naskh Arabic UI's Arabic in one font per
 * weight, made by `iosApp/scripts/make-interface-fonts.py`, since Compose on iOS doesn't fall back from one font of
 * a family to another. Medium pairs Roboto Medium with the regular Arabic, as Android has no medium Arabic face.
 */
actual val InterfaceFont: FontFamily by lazy {
    val regular = bundledFont("QuranInterface-Regular.ttf")
    val medium = bundledFont("QuranInterface-Medium.ttf")
    if (regular == null || medium == null) FontFamily.SansSerif
    else FontFamily(
        Font("QuranInterface-Regular", regular, FontWeight.Normal),
        Font("QuranInterface-Medium", medium, FontWeight.Medium)
    )
}
