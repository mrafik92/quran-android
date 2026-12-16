package io.github.mrafik92.quran

import androidx.compose.runtime.Composable
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import kotlin.math.ceil

/**
 * The bounds of the ink a run of text puts down at a size in pixels, relative to its start on the baseline and
 * rounded out to whole pixels. The ornaments center titles, the basmala and the hizb mark by their ink.
 */
typealias InkBounds = (text: String, size: Float) -> Rect

/**
 * Glyph bounds for [font] from the platform's text engine, which Compose does not expose, or null where the
 * platform has none to offer, and [rasterInkBounds] finds them instead. On Android it is `Paint.getTextBounds` of
 * the typeface Compose resolved for [font], so the ornaments stay on the pixels they always had.
 */
@Composable
expect fun rememberPlatformInkBounds(font: FontFamily): InkBounds?

/**
 * The ink of the first line of [layout], laid out at [size] pixels, found by drawing it and reading the pixels
 * back: the smallest box of whole pixels that holds every pixel the text touches. This gives the same box as
 * `Paint.getTextBounds` but for a pixel at an edge that the glyph's outline only grazes.
 */
fun rasterInkBounds(layout: TextLayoutResult, size: Float): Rect {
    if (layout.layoutInput.text.isEmpty()) return Rect.Zero
    // Room for marks above and below the line box and for overhangs past the advance. The run starts on whole
    // pixels, at x = pad on the baseline at y = baseline, as text drawn by a Paint does.
    val pad = ceil(size).toInt().coerceAtLeast(1)
    val left = layout.getLineLeft(0)
    val baseline = pad + ceil(layout.getLineBaseline(0)).toInt()
    val width = ceil(layout.getLineRight(0) - left).toInt() + 2 * pad
    val height = baseline + layout.size.height + pad
    val bitmap = ImageBitmap(width, height)
    CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(bitmap), Size(width.toFloat(), height.toFloat())) {
        drawText(layout, Color.Black, Offset(pad - left, baseline - layout.getLineBaseline(0)))
    }
    val pixels = IntArray(width * height)
    bitmap.readPixels(pixels)
    var minX = width
    var minY = height
    var maxX = -1
    var maxY = -1
    for (y in 0 until height) for (x in 0 until width) {
        if (pixels[y * width + x] ushr 24 != 0) {
            if (x < minX) minX = x
            if (x > maxX) maxX = x
            if (y < minY) minY = y
            if (y > maxY) maxY = y
        }
    }
    if (maxX < 0) return Rect.Zero
    return Rect((minX - pad).toFloat(), (minY - baseline).toFloat(), (maxX + 1 - pad).toFloat(), (maxY + 1 - baseline).toFloat())
}
