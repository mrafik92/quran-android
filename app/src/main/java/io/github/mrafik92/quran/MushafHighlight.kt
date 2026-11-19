package io.github.mrafik92.quran

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.util.lerp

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

internal fun DrawScope.drawMushafHighlights(
    bands: List<SelectionArea>,
    highlight: List<Rect>,
    shadedPassages: Set<VerseKey>,
    palette: MushafPalette
) {
    bands.forEach { area ->
        val bounds = area.bounds
        if (area.key in shadedPassages) {
            drawRect(palette.passage, Offset(bounds.left, bounds.top), Size(bounds.width, bounds.height))
        }
    }
    highlight.forEach { bounds ->
        drawRect(palette.selection, Offset(bounds.left, bounds.top), Size(bounds.width, bounds.height))
    }
}
