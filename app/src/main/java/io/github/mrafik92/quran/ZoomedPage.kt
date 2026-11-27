package io.github.mrafik92.quran

import android.graphics.Paint
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.core.content.res.ResourcesCompat
import kotlin.math.min

/** Zoom range for large text, relative to the size that fits a full mushaf line across the screen. */
internal const val MinZoom = 1f
internal const val MaxZoom = 3f

private sealed interface ZoomRow {
    val top: Float
    data class Words(override val top: Float, val words: List<WordPosition>) : ZoomRow
    data class Heading(override val top: Float, val surah: Int) : ZoomRow
    data class Basmala(override val top: Float) : ZoomRow
}

private class ZoomLayout(
    val rows: List<ZoomRow>,
    val selections: List<SelectionArea>,
    val lineHeight: Float,
    val height: Float,
    val paint: Paint
)

/**
 * Large text: the page's words reflowed at [zoom] times the page size and scrolled vertically.
 * Surah titles and the basmala keep their own centered lines.
 */
@Composable
internal fun ZoomedMadaniPage(
    page: MadaniPage,
    quran: Quran,
    selectedAyah: VerseKey?,
    shadedPassages: Set<VerseKey>,
    zoom: Float,
    pressedWord: MadaniWord?,
    recall: RecallPractice?,
    onAyah: (VerseKey) -> Unit,
    onWord: (MadaniWord, Rect) -> Unit,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    val context = LocalContext.current
    val palette = LocalMushafPalette.current
    val amiri = remember(context) { ResourcesCompat.getFont(context, R.font.amiri_quran) }
    val selectAyah by rememberUpdatedState(onAyah)
    val showWord by rememberUpdatedState(onWord)
    val practice by rememberUpdatedState(recall)
    val order = remember(page) { page.recallOrder() }
    val nextHidden = recall?.nextHidden(order)
    val scroll = rememberScrollState()
    val placement = remember { arrayOfNulls<LayoutCoordinates>(1) }
    BoxWithConstraints(modifier) {
        val width = with(density) { maxWidth.toPx() }
        val viewport = with(density) { maxHeight.toPx() }
        val layout = remember(page, width, zoom) { layoutZoomed(page, width, zoom) }
        val bands = remember(layout, width) { fullWidthHighlightBands(layout.selections, width) }
        val highlight = rememberAyahHighlight(bands, selectedAyah)
        val surahTitles = page.lines.filterIsInstance<MadaniLine.Heading>().associate { heading ->
            heading.surah to stringResource(R.string.surah_title, quran.surahs[heading.surah - 1].arabic)
        }
        // Keep the whole selected or reciting ayah in view, every line of it, with a line of room around it.
        LaunchedEffect(selectedAyah, layout) {
            val areas = layout.selections.filter { it.key == selectedAyah }
            if (areas.isEmpty()) return@LaunchedEffect
            val margin = layout.lineHeight * 0.75f
            val top = areas.minOf { it.bounds.top } - margin
            val bottom = areas.maxOf { it.bounds.bottom } + margin
            val shown = scroll.value.toFloat()
            val target = when {
                top < shown || bottom - top > viewport -> top
                bottom > shown + viewport -> bottom - viewport
                else -> return@LaunchedEffect
            }
            scroll.animateScrollTo(target.toInt().coerceIn(0, scroll.maxValue))
        }
        // During recall practice, scroll on as revealing reaches the bottom, keeping the next slot in view.
        LaunchedEffect(nextHidden, layout) {
            val next = nextHidden ?: return@LaunchedEffect
            val row = layout.rows.filterIsInstance<ZoomRow.Words>().firstOrNull { row -> row.words.any { it.word.ref == next } }
                ?: return@LaunchedEffect
            val shown = scroll.value.toFloat()
            val margin = layout.lineHeight * 0.75f
            val target = when {
                row.top - margin < shown -> row.top - margin
                row.top + layout.lineHeight + margin > shown + viewport -> row.top + layout.lineHeight + margin - viewport
                else -> return@LaunchedEffect
            }
            scroll.animateScrollTo(target.toInt().coerceIn(0, scroll.maxValue))
        }
        val readingNodes = remember(layout, bands) {
            pageReadingNodes(bands, layout.rows.mapNotNull { row ->
                val bounds = Rect(0f, row.top, width, row.top + layout.lineHeight)
                when (row) {
                    is ZoomRow.Heading -> PageReadingNode.Heading(row.surah, bounds)
                    is ZoomRow.Basmala -> PageReadingNode.Basmala(bounds)
                    is ZoomRow.Words -> null
                }
            })
        }
        Box(Modifier.fillMaxWidth().verticalScroll(scroll)) { Canvas(
            Modifier.fillMaxWidth()
                .height(with(density) { layout.height.toDp() })
                .onGloballyPositioned { placement[0] = it }
                .pointerInput(layout) {
                    detectTapGestures(
                        onTap = { point ->
                            val recalling = practice
                            if (recalling?.tapReveals == true) {
                                recalling.revealNext(order)
                            } else {
                                layout.selections.firstOrNull { it.bounds.contains(point) }?.let { selectAyah(it.key) }
                            }
                        },
                        onLongPress = { point ->
                            val pressed = layout.rows.asSequence().filterIsInstance<ZoomRow.Words>().flatMap { it.words.asSequence() }
                                .firstOrNull { !it.word.marker && it.bounds.contains(point) }
                            val recalling = practice
                            when {
                                pressed == null -> Unit
                                recalling != null && recalling.isHidden(pressed.word.ref) -> recalling.onSelectStart(pressed.word.key)
                                else -> showWord(pressed.word, placement[0]?.inWindow(pressed.bounds) ?: pressed.bounds)
                            }
                        }
                    )
                }
        ) {
            drawMushafHighlights(bands, highlight.value, shadedPassages, palette, fill = recall == null)
            val paint = layout.paint
            if (pressedWord != null) {
                layout.rows.filterIsInstance<ZoomRow.Words>().firstNotNullOfOrNull { row ->
                    row.words.firstOrNull { it.word == pressedWord }?.let { row to it }
                }?.let { (row, placed) ->
                    val width = paint.measureText(placed.word.glyphs)
                    drawPressedWord(placed.x, row.top, placed.x + width, row.top + layout.lineHeight, palette)
                }
            }
            drawIntoCanvas { canvas ->
                layout.rows.forEach { row ->
                    val center = row.top + layout.lineHeight / 2
                    when (row) {
                        is ZoomRow.Words -> {
                            val baseline = center - (paint.ascent() + paint.descent()) / 2
                            row.words.forEach { placed ->
                                val word = placed.word
                                if (recall != null && !word.marker && recall.isHidden(word.ref)) {
                                    drawHiddenWord(
                                        placed.x, row.top, placed.x + paint.measureText(word.glyphs),
                                        row.top + layout.lineHeight, word.ref == nextHidden, palette
                                    )
                                } else {
                                    paint.color = (if (word.marker) palette.gold else palette.ink).toArgb()
                                    canvas.nativeCanvas.drawText(word.glyphs, placed.x, baseline, paint)
                                    recall?.marks?.get(word.ref)?.let { mark ->
                                        drawWordMark(
                                            placed.x, row.top, placed.x + paint.measureText(word.glyphs),
                                            row.top + layout.lineHeight, mark, palette
                                        )
                                    }
                                }
                            }
                        }
                        is ZoomRow.Heading -> drawSurahHeading(
                            canvas.nativeCanvas, surahTitles.getValue(row.surah), 0f, size.width,
                            center, layout.lineHeight, paint.textSize, amiri, palette
                        )
                        is ZoomRow.Basmala -> drawBasmala(
                            canvas.nativeCanvas, quran.verses.getValue(1).first().text, size.width / 2, center,
                            layout.lineHeight, paint.textSize, size.width, amiri, palette
                        )
                    }
                }
            }
        }
            PageReadingOverlay(readingNodes, page, quran, selectedAyah, recall, order, selectAyah, { word ->
                val bounds = layout.rows.filterIsInstance<ZoomRow.Words>()
                    .firstNotNullOf { row -> row.words.firstOrNull { it.word == word } }.bounds
                showWord(word, placement[0]?.inWindow(bounds) ?: bounds)
            }, Modifier.matchParentSize())
        }
    }
}

private fun layoutZoomed(page: MadaniPage, width: Float, zoom: Float): ZoomLayout {
    // A full mushaf line is about 17 ems plus word gaps, so this matches the page size at zoom 1.
    val size = width / 18f * zoom.coerceIn(MinZoom, MaxZoom)
    val lineHeight = size * 1.4f
    val minGap = size * 0.25f
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = page.font
        textSize = size
    }
    val rows = mutableListOf<ZoomRow>()
    val selections = mutableListOf<SelectionArea>()
    // Start half a line down so marks above the first line are never clipped by the top edge.
    var top = lineHeight * 0.5f
    fun flow(words: List<MadaniWord>) {
        val widths = words.map { paint.measureText(it.glyphs) }
        val lines = mutableListOf<IntRange>()
        var start = 0
        var used = 0f
        widths.forEachIndexed { index, wordWidth ->
            if (index > start && used + minGap + wordWidth > width) {
                lines += start until index
                start = index
                used = wordWidth
            } else {
                used += if (index == start) wordWidth else minGap + wordWidth
            }
        }
        if (start < words.size) lines += start until words.size
        lines.forEachIndexed { lineNumber, range ->
            val sum = range.sumOf { widths[it].toDouble() }.toFloat()
            val count = range.count()
            // Justify full lines like the mushaf, but leave a paragraph's last line ragged.
            val justified = (width - sum) / (count - 1).coerceAtLeast(1)
            val gap = if (lineNumber < lines.lastIndex && count > 1) min(justified, size * 0.6f) else minGap
            var right = width
            val placed = range.map { index ->
                val left = right - widths[index]
                val word = words[index]
                val area = Rect(left - gap / 2, top, right + gap / 2, top + lineHeight)
                val prior = selections.lastOrNull()
                if (prior?.key == word.key && prior.bounds.top == top) {
                    selections[selections.lastIndex] = SelectionArea(word.key, Rect(area.left, top, prior.bounds.right, top + lineHeight))
                } else {
                    selections += SelectionArea(word.key, area)
                }
                right = left - gap
                WordPosition(word, left, area)
            }
            rows += ZoomRow.Words(top, placed)
            top += lineHeight
        }
    }
    val pending = mutableListOf<MadaniWord>()
    page.lines.forEach { line ->
        when (line) {
            is MadaniLine.Text -> pending += line.words
            is MadaniLine.Heading, MadaniLine.Basmala -> {
                if (pending.isNotEmpty()) flow(pending.toList()).also { pending.clear() }
                rows += if (line is MadaniLine.Heading) ZoomRow.Heading(top, line.surah) else ZoomRow.Basmala(top)
                top += lineHeight
            }
        }
    }
    if (pending.isNotEmpty()) flow(pending)
    // Extra room after the last line, so the final ayah can scroll clear of the page footer.
    return ZoomLayout(rows, selections, lineHeight, top + lineHeight * 1.5f, paint)
}
