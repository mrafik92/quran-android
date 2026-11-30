package io.github.mrafik92.quran

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp

/** An ayah's characters in a page section's text, from [start] up to but not including [end]. */
internal data class AyahRange(val key: VerseKey, val start: Int, val end: Int)

/**
 * Splits each ayah's character range at the text's line breaks. [lines] holds each line's character range and
 * [bounds] gives the area of one line's part of an ayah, or null when that part has nothing to draw. Areas come
 * out in reading order.
 */
internal fun ayahLineAreas(
    ayat: List<AyahRange>,
    lines: List<IntRange>,
    bounds: (line: Int, start: Int, end: Int) -> Rect?
): List<SelectionArea> = ayat.flatMap { ayah ->
    lines.mapIndexedNotNull { line, range ->
        val start = maxOf(ayah.start, range.first)
        val end = minOf(ayah.end, range.last + 1)
        if (start < end) bounds(line, start, end)?.let { SelectionArea(ayah.key, it) } else null
    }
}

/** Meets neighbouring ayat on a line halfway across the space between them, as on the Madani page. */
internal fun joinAdjacentAreas(areas: List<SelectionArea>): List<SelectionArea> =
    areas.mapIndexed { index, area ->
        val bounds = area.bounds
        // RTL order: the previous area on the line sits to the right, the next one to the left.
        val right = areas.getOrNull(index - 1)?.bounds?.takeIf { it.top == bounds.top }
            ?.let { (it.left + bounds.right) / 2 } ?: bounds.right
        val left = areas.getOrNull(index + 1)?.bounds?.takeIf { it.top == bounds.top }
            ?.let { (bounds.left + it.right) / 2 } ?: bounds.left
        area.copy(bounds = Rect(left, bounds.top, right, bounds.bottom))
    }

internal fun fullWidthHighlightBands(selections: List<SelectionArea>, width: Float): List<SelectionArea> =
    selections.mapIndexed { index, area ->
        val bounds = area.bounds
        // RTL order: extend only the outer spans to the column edges.
        val right = if (selections.getOrNull(index - 1)?.bounds?.top == bounds.top) bounds.right else width
        val left = if (selections.getOrNull(index + 1)?.bounds?.top == bounds.top) bounds.left else 0f
        area.copy(bounds = Rect(left, bounds.top, right, bounds.bottom))
    }

@Composable
internal fun rememberAyahHighlight(bands: List<SelectionArea>, selectedAyah: VerseKey?): State<List<Rect>> {
    val target = remember(bands, selectedAyah) { bands.filter { it.key == selectedAyah }.map { it.bounds } }
    val visible = remember(bands) { mutableStateOf(target) }
    LaunchedEffect(visible, target) {
        val previous = visible.value
        if (previous.isNotEmpty() && target.isNotEmpty() && previous != target) {
            val strips = pairHighlightBands(previous, target)
            animate(initialValue = 0f, targetValue = 1f, animationSpec = tween(280)) { fraction, _ ->
                visible.value = strips.map { it.at(fraction) }
            }
        }
        visible.value = target
    }
    return visible
}

internal data class HighlightStrip(val start: Rect, val end: Rect) {
    fun at(fraction: Float): Rect = Rect(
        lerp(start.left, end.left, fraction),
        lerp(start.top, end.top, fraction),
        lerp(start.right, end.right, fraction),
        lerp(start.bottom, end.bottom, fraction)
    )
}

internal fun pairHighlightBands(start: List<Rect>, end: List<Rect>): List<HighlightStrip> {
    // Split at both shapes' line boundaries so the animation preserves each outline at its endpoint.
    val cuts = ((0..start.size).map { it.toFloat() / start.size } +
        (0..end.size).map { it.toFloat() / end.size }).distinct().sorted()
    return cuts.zipWithNext { top, bottom ->
        HighlightStrip(start.slice(top, bottom), end.slice(top, bottom))
    }
}

private fun List<Rect>.slice(top: Float, bottom: Float): Rect {
    val index = (((top + bottom) / 2) * size).toInt().coerceAtMost(lastIndex)
    val band = this[index]
    return Rect(
        band.left, lerp(band.top, band.bottom, (top * size - index).coerceIn(0f, 1f)),
        band.right, lerp(band.top, band.bottom, (bottom * size - index).coerceIn(0f, 1f))
    )
}

/**
 * Where the highlighted ayah is marked. In reading, [fills] covers each of its [highlight] bands. In recall practice
 * ([practice]) the page stays plain and [cues] holds a bar of [cueWidth] at [cueX] beside each band instead, inset
 * by up to [maxInset] from the band's top and bottom.
 */
internal data class AyahMarks(val fills: List<Rect>, val cues: List<Rect>)

internal fun ayahMarks(highlight: List<Rect>, practice: Boolean, cueX: Float, cueWidth: Float, maxInset: Float): AyahMarks =
    if (!practice) {
        AyahMarks(highlight, emptyList())
    } else {
        AyahMarks(emptyList(), highlight.map { bounds ->
            val inset = minOf(maxInset, bounds.height * 0.15f)
            Rect(cueX, bounds.top + inset, cueX + cueWidth, bounds.bottom - inset)
        })
    }

/**
 * Draws the passage shading under [bands] and marks the [highlight]ed ayah. In reading the selection fill alone marks
 * it. During recall practice ([fill] off) a high-contrast bar marks it in the reader's side padding, on the right or
 * left as [cueOnRight] says, clear of the glyphs.
 */
internal fun DrawScope.drawMushafHighlights(
    bands: List<SelectionArea>,
    highlight: List<Rect>,
    shadedPassages: Set<VerseKey>,
    palette: MushafPalette,
    cueOnRight: Boolean = true,
    fill: Boolean = true
) {
    bands.forEach { area ->
        val bounds = area.bounds
        if (area.key in shadedPassages) {
            drawRect(palette.passage, Offset(bounds.left, bounds.top), Size(bounds.width, bounds.height))
        }
    }
    val cueWidth = 3.dp.toPx()
    val cueGap = 2.dp.toPx()
    val cueX = if (cueOnRight) size.width + cueGap else -cueGap - cueWidth
    val marks = ayahMarks(highlight, practice = !fill, cueX, cueWidth, maxInset = 3.dp.toPx())
    marks.fills.forEach { drawRect(palette.selection, it.topLeft, it.size) }
    marks.cues.forEach { drawRoundRect(palette.selectionCue, it.topLeft, it.size, CornerRadius(cueWidth / 2)) }
}

/**
 * Marks the word whose meaning card is open with a soft rounded fill behind its glyphs, spanning [left] to
 * [right] on the line from [top] to [bottom].
 */
internal fun DrawScope.drawPressedWord(left: Float, top: Float, right: Float, bottom: Float, palette: MushafPalette) {
    val height = bottom - top
    val padX = height * 0.08f
    val inset = height * 0.05f
    drawRoundRect(
        palette.selectionCue,
        Offset(left - padX, top + inset),
        Size(right - left + padX * 2, height - inset * 2),
        CornerRadius(height * 0.2f),
        alpha = if (palette.dark) 0.22f else 0.16f
    )
}

/**
 * Draws a hidden word as a blank slot the width of its glyphs, spanning [left] to [right] on the line from [top]
 * to [bottom]. [next] marks the word a tap reveals, so the reader can see where recall continues.
 */
internal fun DrawScope.drawHiddenWord(
    left: Float, top: Float, right: Float, bottom: Float, next: Boolean, palette: MushafPalette
) {
    val height = (bottom - top) * 0.28f
    val y = top + (bottom - top - height) / 2
    drawRoundRect(
        if (next) palette.selectionCue else palette.ink,
        Offset(left, y),
        Size(right - left, height),
        CornerRadius(height / 2),
        alpha = when {
            next -> if (palette.dark) 0.4f else 0.28f
            else -> if (palette.dark) 0.13f else 0.08f
        }
    )
}

private val MistakeLight = androidx.compose.ui.graphics.Color(0xFFB3261E)
private val MistakeDark = androidx.compose.ui.graphics.Color(0xFFF2B8B5)

/**
 * Underlines a word recitation marked, below its glyphs on the line from [top] to [bottom]: a thin solid line in
 * the mistake color for a missed or wrong word, and a dotted gold line for a word the reciter asked for. The shape
 * of the line tells them apart from plain words without relying on color, which tajweed glyphs keep their own of.
 * Both are kept light, so a mistake is noted without shouting over the ayah.
 */
internal fun DrawScope.drawWordMark(left: Float, top: Float, right: Float, bottom: Float, mark: WordMark, palette: MushafPalette) {
    val height = bottom - top
    val stroke = maxOf(height * 0.035f, 1.5.dp.toPx())
    val y = bottom - height * 0.08f
    if (mark == WordMark.Prompted) {
        val dot = stroke * 1.3f
        var x = right - dot / 2
        while (x >= left) {
            drawCircle(palette.gold, dot / 2, Offset(x, y))
            x -= dot * 2.2f
        }
    } else {
        drawRoundRect(
            if (palette.dark) MistakeDark else MistakeLight,
            Offset(left, y - stroke / 2), Size(right - left, stroke), CornerRadius(stroke / 2),
            alpha = 0.75f
        )
    }
}
