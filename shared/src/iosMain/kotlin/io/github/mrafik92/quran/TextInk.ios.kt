package io.github.mrafik92.quran

import androidx.compose.runtime.Composable
import androidx.compose.ui.text.font.FontFamily

/** Compose on Apple platforms gives no access to its Skia typeface, so the glyph text measures ink by drawing. */
@Composable
actual fun rememberPlatformInkBounds(font: FontFamily): InkBounds? = null
