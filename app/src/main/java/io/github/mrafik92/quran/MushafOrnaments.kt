package io.github.mrafik92.quran

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.res.ResourcesCompat
import kotlin.math.min
import androidx.compose.foundation.Canvas as ComposeCanvas

/** The hizb mark, as the Madani mushaf prints it: an eight-petal flower, which is Amiri's form of it. */
internal const val HizbMark = "\u06DE"

/** Draws [HizbMark] in [typeface] with its ink centered on [x], [y] and its larger side [inkSize] long. */
internal fun drawHizbMark(canvas: Canvas, x: Float, y: Float, inkSize: Float, typeface: Typeface?, color: Int) {
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.typeface = typeface
        this.color = color
        textSize = 100f
    }
    val bounds = android.graphics.Rect()
    paint.getTextBounds(HizbMark, 0, HizbMark.length, bounds)
    paint.textSize *= inkSize / maxOf(bounds.width(), bounds.height(), 1)
    paint.getTextBounds(HizbMark, 0, HizbMark.length, bounds)
    canvas.drawText(HizbMark, x - bounds.exactCenterX(), y - bounds.exactCenterY(), paint)
}

/** The hizb mark beside the page header's quarter label, the same Amiri glyph as in the page margin. */
@Composable
internal fun HizbMarkIcon(modifier: Modifier = Modifier) {
    val gold = MushafGold
    val context = LocalContext.current
    val amiri = remember(context) { ResourcesCompat.getFont(context, R.font.amiri_quran) }
    ComposeCanvas(modifier) {
        drawIntoCanvas { drawHizbMark(it.nativeCanvas, size.width / 2, size.height / 2, size.minDimension, amiri, gold.toArgb()) }
    }
}

/**
 * Draws the frame of a surah title across [left]..[right], [top]..[bottom]: a double rule with a tinted band, a
 * hizb mark at each end, and a pointed cartouche [titleWidth] wide in the middle for the title.
 */
internal fun drawSurahFrame(
    canvas: Canvas,
    left: Float,
    top: Float,
    right: Float,
    bottom: Float,
    titleWidth: Float,
    typeface: Typeface?,
    palette: MushafPalette
) {
    val height = bottom - top
    val gold = palette.gold.toArgb()
    val rule = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = gold
        style = Paint.Style.STROKE
        strokeWidth = height * 0.03f
    }
    val outer = RectF(left, top, right, bottom).apply { inset(rule.strokeWidth / 2, rule.strokeWidth / 2) }
    val inner = RectF(outer).apply { inset(height * 0.12f, height * 0.12f) }
    val band = Path().apply {
        fillType = Path.FillType.EVEN_ODD
        addRect(outer, Path.Direction.CW)
        addRect(inner, Path.Direction.CW)
    }
    canvas.drawPath(band, Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = gold
        alpha = 0x2E
    })
    canvas.drawRect(outer, rule)
    canvas.drawRect(inner, Paint(rule).apply { strokeWidth = rule.strokeWidth * 0.6f })
    val markSize = inner.height() * 0.6f
    val markInset = inner.height() * 0.6f
    drawHizbMark(canvas, inner.left + markInset, inner.centerY(), markSize, typeface, gold)
    drawHizbMark(canvas, inner.right - markInset, inner.centerY(), markSize, typeface, gold)
    // A pointed cartouche, its tips reaching toward the marks, holds the title.
    val tip = inner.height() / 2
    val half = min(titleWidth / 2 + tip * 0.7f, inner.width() / 2 - markInset - markSize / 2 - tip * 1.2f)
    val cartouche = Path().apply {
        moveTo(inner.centerX() - half - tip, inner.centerY())
        lineTo(inner.centerX() - half, inner.top)
        lineTo(inner.centerX() + half, inner.top)
        lineTo(inner.centerX() + half + tip, inner.centerY())
        lineTo(inner.centerX() + half, inner.bottom)
        lineTo(inner.centerX() - half, inner.bottom)
        close()
    }
    canvas.drawPath(cartouche, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = palette.paper.toArgb() })
    canvas.drawPath(cartouche, Paint(rule).apply { strokeWidth = rule.strokeWidth * 0.6f })
}

/**
 * Draws a framed surah title on a Madani page line centered at [centerY]. The title is set in Amiri at
 * [textSize], the size of the page's own text scaled to Amiri's smaller letters, and shrinks only to fit.
 */
internal fun drawSurahHeading(
    canvas: Canvas,
    title: String,
    left: Float,
    right: Float,
    centerY: Float,
    lineHeight: Float,
    textSize: Float,
    typeface: Typeface?,
    palette: MushafPalette
) {
    val height = lineHeight * 0.92f
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.typeface = typeface
        textAlign = Paint.Align.CENTER
        color = palette.ink.toArgb()
        this.textSize = textSize * 1.2f
    }
    val bounds = android.graphics.Rect()
    paint.getTextBounds(title, 0, title.length, bounds)
    // Leave the title room inside the inner rule, and the marks room at the ends.
    val fit = min(height * 0.62f / bounds.height(), (right - left - height * 3.4f) / bounds.width())
    if (fit < 1f) paint.textSize *= fit
    drawSurahFrame(
        canvas, left, centerY - height / 2, right, centerY + height / 2, paint.measureText(title), typeface, palette
    )
    drawInkCentered(canvas, title, (left + right) / 2, centerY, paint)
}

/** Draws the basmala in ink close to the page's text size, kept within its line and [maxWidth]. */
internal fun drawBasmala(
    canvas: Canvas,
    text: String,
    x: Float,
    centerY: Float,
    lineHeight: Float,
    textSize: Float,
    maxWidth: Float,
    typeface: Typeface?,
    palette: MushafPalette
) {
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.typeface = typeface
        textAlign = Paint.Align.CENTER
        color = palette.ink.toArgb()
        // Amiri's letters are smaller for their size than the QPC page fonts'.
        this.textSize = textSize * 1.8f
    }
    val bounds = android.graphics.Rect()
    paint.getTextBounds(text, 0, text.length, bounds)
    // The page's own lines reach about a line height from their top marks to their bottom marks.
    val fit = min(lineHeight * 1.15f / bounds.height(), maxWidth / bounds.width())
    if (fit < 1f) paint.textSize *= fit
    drawInkCentered(canvas, text, x, centerY, paint)
}

/**
 * The page number in a gold double-ruled frame, followed by the most detailed of [variants] that fits the width
 * the frame is given (for example the juz and the hizb division, then the juz alone, then nothing), each part set
 * apart by a thin rule. Tapping it opens Go to page. [description] is what TalkBack reads.
 */
@Composable
internal fun PageMarker(
    page: String,
    variants: List<List<String>>,
    description: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalMushafPalette.current
    val goLabel = stringResource(R.string.go_to_page)
    val measurer = rememberTextMeasurer()
    val style = TextStyle(fontSize = 13.sp)
    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        val density = LocalDensity.current
        val available = with(density) { maxWidth.toPx() }
        val padding = with(density) { (MarkerPadding * 2).toPx() }
        // Each part after the page number adds a rule and a gap at each side of it.
        val perPart = with(density) { (MarkerGap * 2 + 1.dp).toPx() }
        fun width(text: String, size: TextStyle = style) = measurer.measure(text, size).size.width.toFloat()
        val pageWidth = width(page, style.copy(fontSize = 14.sp))
        val parts = variants.firstOrNull { parts ->
            padding + pageWidth + parts.sumOf { (perPart + width(it)).toDouble() } <= available
        } ?: emptyList()
        Row(
            Modifier.clip(CircleShape)
                .clickable(role = Role.Button, onClickLabel = goLabel, onClick = onClick)
                .semantics { contentDescription = description }
                .height(40.dp)
                .drawBehind { drawPageFrame(palette) }
                .padding(horizontal = MarkerPadding),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(MarkerGap)
        ) {
            Text(page, Modifier.clearAndSetSemantics {}, color = palette.ink, style = style.copy(fontSize = 14.sp), maxLines = 1)
            parts.forEach { part ->
                Box(Modifier.width(1.dp).height(16.dp).background(palette.gold))
                Text(part, Modifier.clearAndSetSemantics {}, color = palette.ink, style = style, maxLines = 1, softWrap = false)
            }
        }
    }
}

private val MarkerPadding = 14.dp
private val MarkerGap = 8.dp

/** A capsule tinted like a passage band, ruled twice in gold, inset from the touch target's top and bottom. */
private fun DrawScope.drawPageFrame(palette: MushafPalette) {
    val inset = 5.dp.toPx()
    val height = size.height - inset * 2
    val outer = 1.2.dp.toPx()
    val gap = 3.dp.toPx()
    drawRoundRect(palette.passage, Offset(0f, inset), Size(size.width, height), CornerRadius(height / 2))
    drawRoundRect(
        palette.gold, Offset(outer / 2, inset + outer / 2), Size(size.width - outer, height - outer),
        CornerRadius((height - outer) / 2), style = Stroke(outer)
    )
    val innerHeight = height - gap * 2
    drawRoundRect(
        palette.gold, Offset(gap, inset + gap), Size(size.width - gap * 2, innerHeight),
        CornerRadius(innerHeight / 2), style = Stroke(0.6.dp.toPx())
    )
}
