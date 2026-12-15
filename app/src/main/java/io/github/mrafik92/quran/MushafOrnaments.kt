package io.github.mrafik92.quran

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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.min
import androidx.compose.foundation.Canvas as ComposeCanvas

/** The hizb mark, as the Madani mushaf prints it: an eight-petal flower, which is Amiri's form of it. */
internal const val HizbMark = "\u06DE"

/** Draws [HizbMark] in [amiri] with its ink centered on [x], [y] and its larger side [inkSize] long. */
internal fun DrawScope.drawHizbMark(amiri: GlyphText, x: Float, y: Float, inkSize: Float, color: Color) {
    val reference = amiri.inkBounds(HizbMark, 100f)
    val size = 100f * (inkSize / maxOf(reference.width, reference.height, 1f))
    val bounds = amiri.inkBounds(HizbMark, size)
    amiri.draw(this, HizbMark, size, x - bounds.center.x, y - bounds.center.y, color)
}

/** The hizb mark beside the page header's quarter label, the same Amiri glyph as in the page margin. */
@Composable
internal fun HizbMarkIcon(modifier: Modifier = Modifier) {
    val gold = MushafGold
    val amiri = rememberGlyphText(QuranCalligraphy)
    ComposeCanvas(modifier) {
        drawHizbMark(amiri, size.width / 2, size.height / 2, size.minDimension, gold)
    }
}

/**
 * Draws the frame of a surah title across [left]..[right], [top]..[bottom]: a double rule with a tinted band, a
 * hizb mark at each end, and a pointed cartouche [titleWidth] wide in the middle for the title.
 */
internal fun DrawScope.drawSurahFrame(
    left: Float,
    top: Float,
    right: Float,
    bottom: Float,
    titleWidth: Float,
    amiri: GlyphText,
    palette: MushafPalette
) {
    val height = bottom - top
    val gold = palette.gold
    val rule = height * 0.03f
    val outer = Rect(left, top, right, bottom).deflate(rule / 2)
    val inner = outer.deflate(height * 0.12f)
    val band = Path().apply {
        fillType = PathFillType.EvenOdd
        addRect(outer)
        addRect(inner)
    }
    drawPath(band, gold.copy(alpha = 0x2E / 255f))
    drawRect(gold, outer.topLeft, outer.size, style = Stroke(rule))
    drawRect(gold, inner.topLeft, inner.size, style = Stroke(rule * 0.6f))
    val markSize = inner.height * 0.6f
    val markInset = inner.height * 0.6f
    drawHizbMark(amiri, inner.left + markInset, inner.center.y, markSize, gold)
    drawHizbMark(amiri, inner.right - markInset, inner.center.y, markSize, gold)
    // A pointed cartouche, its tips reaching toward the marks, holds the title.
    val tip = inner.height / 2
    val half = min(titleWidth / 2 + tip * 0.7f, inner.width / 2 - markInset - markSize / 2 - tip * 1.2f)
    val cartouche = Path().apply {
        moveTo(inner.center.x - half - tip, inner.center.y)
        lineTo(inner.center.x - half, inner.top)
        lineTo(inner.center.x + half, inner.top)
        lineTo(inner.center.x + half + tip, inner.center.y)
        lineTo(inner.center.x + half, inner.bottom)
        lineTo(inner.center.x - half, inner.bottom)
        close()
    }
    drawPath(cartouche, palette.paper)
    drawPath(cartouche, gold, style = Stroke(rule * 0.6f))
}

/**
 * Draws a framed surah title on a Madani page line centered at [centerY]. The title is set in Amiri at
 * [textSize], the size of the page's own text scaled to Amiri's smaller letters, and shrinks only to fit.
 */
internal fun DrawScope.drawSurahHeading(
    amiri: GlyphText,
    title: String,
    left: Float,
    right: Float,
    centerY: Float,
    lineHeight: Float,
    textSize: Float,
    palette: MushafPalette
) {
    val height = lineHeight * 0.92f
    var size = textSize * 1.2f
    val bounds = amiri.inkBounds(title, size)
    // Leave the title room inside the inner rule, and the marks room at the ends.
    val fit = min(height * 0.62f / bounds.height, (right - left - height * 3.4f) / bounds.width)
    if (fit < 1f) size *= fit
    drawSurahFrame(
        left, centerY - height / 2, right, centerY + height / 2, amiri.width(title, size), amiri, palette
    )
    drawInkCentered(amiri, title, size, (left + right) / 2, centerY, palette.ink)
}

/** Draws the basmala in ink close to the page's text size, kept within its line and [maxWidth]. */
internal fun DrawScope.drawBasmala(
    amiri: GlyphText,
    text: String,
    x: Float,
    centerY: Float,
    lineHeight: Float,
    textSize: Float,
    maxWidth: Float,
    palette: MushafPalette
) {
    // Amiri's letters are smaller for their size than the QPC page fonts'.
    var size = textSize * 1.8f
    val bounds = amiri.inkBounds(text, size)
    // The page's own lines reach about a line height from their top marks to their bottom marks.
    val fit = min(lineHeight * 1.15f / bounds.height, maxWidth / bounds.width)
    if (fit < 1f) size *= fit
    drawInkCentered(amiri, text, size, x, centerY, palette.ink)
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
    val goLabel = stringResource(Res.string.go_to_page)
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
