package io.github.mrafik92.quran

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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import org.jetbrains.compose.resources.stringResource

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
    val palette = LocalMushafPalette.current
    val glyphs = rememberGlyphText(page.font.family, remember(page) { page.glyphs() })
    val amiri = rememberGlyphText(QuranCalligraphy)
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
        val layout = remember(page, width, zoom, glyphs) { layoutZoomed(page.lines, width, zoom, glyphs::width) }
        val bands = remember(layout, width) { fullWidthHighlightBands(layout.selections, width) }
        val highlight = rememberAyahHighlight(bands, selectedAyah)
        val surahTitles = page.lines.filterIsInstance<MadaniLine.Heading>().associate { heading ->
            heading.surah to stringResource(Res.string.surah_title, quran.surahs[heading.surah - 1].arabic)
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
            val textSize = layout.textSize
            if (pressedWord != null) {
                layout.rows.filterIsInstance<ZoomRow.Words>().firstNotNullOfOrNull { row ->
                    row.words.firstOrNull { it.word == pressedWord }?.let { row to it }
                }?.let { (row, placed) ->
                    val width = glyphs.width(placed.word.glyphs, textSize)
                    drawPressedWord(placed.x, row.top, placed.x + width, row.top + layout.lineHeight, palette)
                }
            }
            layout.rows.forEach { row ->
                val center = row.top + layout.lineHeight / 2
                when (row) {
                    is ZoomRow.Words -> {
                        val baseline = page.font.centeredBaseline(textSize, center)
                        row.words.forEach { placed ->
                            val word = placed.word
                            if (recall != null && !word.marker && recall.isHidden(word.ref)) {
                                drawHiddenWord(
                                    placed.x, row.top, placed.x + glyphs.width(word.glyphs, textSize),
                                    row.top + layout.lineHeight, word.ref == nextHidden, palette
                                )
                            } else {
                                glyphs.draw(
                                    this, word.glyphs, textSize, placed.x, baseline,
                                    if (word.marker) palette.gold else palette.ink
                                )
                                recall?.marks?.get(word.ref)?.let { mark ->
                                    drawWordMark(
                                        placed.x, row.top, placed.x + glyphs.width(word.glyphs, textSize),
                                        row.top + layout.lineHeight, mark, palette
                                    )
                                }
                            }
                        }
                    }
                    is ZoomRow.Heading -> drawSurahHeading(
                        amiri, surahTitles.getValue(row.surah), 0f, size.width,
                        center, layout.lineHeight, textSize, palette
                    )
                    is ZoomRow.Basmala -> drawBasmala(
                        amiri, quran.verses.getValue(1).first().text, size.width / 2, center,
                        layout.lineHeight, textSize, size.width, palette
                    )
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
