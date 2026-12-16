package io.github.mrafik92.quran

import android.graphics.Paint
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.resolveAsTypeface

/** `Paint.getTextBounds` of the typeface Compose resolved for [font]: the bounds the ornaments were placed by. */
@Composable
actual fun rememberPlatformInkBounds(font: FontFamily): InkBounds? {
    val resolver = LocalFontFamilyResolver.current
    val typeface = remember(resolver, font) { resolver.resolveAsTypeface(font) }
    return remember(typeface) {
        { text, size ->
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                this.typeface = typeface.value
                textSize = size
            }
            val bounds = android.graphics.Rect()
            paint.getTextBounds(text, 0, text.length, bounds)
            Rect(bounds.left.toFloat(), bounds.top.toFloat(), bounds.right.toFloat(), bounds.bottom.toFloat())
        }
    }
}
