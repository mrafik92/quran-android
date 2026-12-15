package io.github.mrafik92.quran

import android.graphics.Paint
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.resolveAsTypeface

/**
 * The bounds of the ink a run of text puts down at a size in pixels, relative to its start on the baseline and
 * rounded out to whole pixels. The ornaments center titles, the basmala and the hizb mark by their ink.
 */
internal typealias InkBounds = (text: String, size: Float) -> Rect

/**
 * Glyph bounds for [font] from the platform's text engine, which Compose does not expose. This is the one place
 * the mushaf reaches below Compose's text APIs, and it only measures: on Android it asks `Paint.getTextBounds` of
 * the typeface Compose resolved for [font], so the ornaments stay where they were. Skia's `Font.measureText`
 * gives the same glyph bounds on iOS and macOS.
 */
@Composable
internal fun rememberInkBounds(font: FontFamily): InkBounds {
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
