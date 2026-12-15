package io.github.mrafik92.quran

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFontFamilyResolver
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.min

// The study view shows several ayat from each page, so recently read pages are kept instead of parsed per ayah.
private val recentPages = RecentCache<String, MadaniPage>(8)

@Composable
internal fun rememberMadaniPage(page: Int, tajweed: Boolean): MadaniPage? {
    val context = LocalContext.current
    val assets = context.assets
    val fonts = LocalFontFamilyResolver.current
    val dark = LocalMushafPalette.current.dark
    val cacheKey = "$page:$tajweed:$dark"
    return key(page, tajweed, dark, assets) {
        produceState(recentPages[cacheKey]) {
            value = value ?: withContext(Dispatchers.IO) {
                MadaniPage.read(context, page, tajweed, dark)?.also { madani ->
                    // Load the font file here, off the main thread, rather than when the page is first drawn.
                    fonts.preload(madani.font.family)
                    recentPages.put(cacheKey, madani)
                }
            }
        }.value
    }
}

@Composable
internal fun MadaniPageBody(
    page: MadaniPage,
    quran: Quran,
    selectedAyah: VerseKey?,
    shadedPassages: Set<VerseKey>,
    quarterStarts: Set<VerseKey>,
    outerMarginRight: Boolean,
    pressedWord: MadaniWord?,
    recall: RecallPractice?,
    onAyah: (VerseKey) -> Unit,
    onWord: (MadaniWord, Rect) -> Unit,
    modifier: Modifier = Modifier
) {
    var measured by remember { mutableStateOf(IntSize.Zero) }
    // Read only when a word is pressed, to give the card the word's place in the window.
    val placement = remember { arrayOfNulls<LayoutCoordinates>(1) }
    val nextAyah by rememberUpdatedState(onAyah)
    val showWord by rememberUpdatedState(onWord)
    val practice by rememberUpdatedState(recall)
    val order = remember(page) { page.recallOrder() }
    val nextHidden = recall?.nextHidden(order)
    val palette = LocalMushafPalette.current
    val glyphs = rememberGlyphText(page.font.family, remember(page) { page.glyphs() })
    val amiri = rememberGlyphText(QuranCalligraphy)
    val geometry = remember(page, measured, glyphs) {
        if (measured != IntSize.Zero) layoutPage(page.lines, measured, glyphs::width) else null
    }
    Box(modifier.onSizeChanged { measured = it }) {
        val layout = geometry ?: return@Box
        val bands = remember(layout, measured.width) {
            fullWidthHighlightBands(layout.selections, measured.width.toFloat())
        }
        val highlight = rememberAyahHighlight(bands, selectedAyah)
        val surahTitles = page.lines.filterIsInstance<MadaniLine.Heading>().associate { heading ->
            heading.surah to stringResource(Res.string.surah_title, quran.surahs[heading.surah - 1].arabic)
        }
        val readingNodes = remember(layout, bands) {
            pageReadingNodes(bands, layout.lines.mapNotNull { row ->
                val bounds = Rect(0f, row.top, measured.width.toFloat(), row.top + layout.lineHeight)
                when (val line = row.line) {
                    is MadaniLine.Heading -> PageReadingNode.Heading(line.surah, bounds)
                    MadaniLine.Basmala -> PageReadingNode.Basmala(bounds)
                    is MadaniLine.Text -> null
                }
            })
        }
        Canvas(
            Modifier.fillMaxSize()
                .onGloballyPositioned { placement[0] = it }
                .pointerInput(layout) {
                    detectTapGestures(
                        onTap = { point ->
                            val recalling = practice
                            if (recalling?.tapReveals == true) {
                                recalling.revealNext(order)
                            } else {
                                layout.selections.firstOrNull { it.bounds.contains(point) }?.let { nextAyah(it.key) }
                            }
                        },
                        onLongPress = { point ->
                            // A hidden word's meaning would give it away, so long-pressing one starts practice
                            // from its ayah instead.
                            val pressed = layout.lines.asSequence().flatMap { it.words.asSequence() }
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
            // Keep the practice cue in the margin opposite the hizb markers.
            drawMushafHighlights(
                bands, highlight.value, shadedPassages, palette, cueOnRight = !outerMarginRight, fill = recall == null
            )
            if (pressedWord != null) {
                layout.lines.firstNotNullOfOrNull { row ->
                    row.words.firstOrNull { it.word == pressedWord }?.let { row to it }
                }?.let { (row, placed) ->
                    val width = glyphs.width(placed.word.glyphs, layout.textSize) * row.scale
                    drawPressedWord(placed.x, row.top, placed.x + width, row.top + layout.lineHeight, palette)
                }
            }
            // Mark each hizb quarter in the outer margin beside the line where its ayah begins, centered in
            // the gap between the line's end and the screen edge.
            val gap = MushafPagePadding.toPx() + layout.edge
            val offset = (MushafPagePadding.toPx() - layout.edge) / 2
            val marginX = if (outerMarginRight) size.width + offset else -offset
            val markSize = min(10.dp.toPx(), gap - 1.dp.toPx())
            layout.lines.flatMap { row -> row.words.map { row to it.word.key } }
                .distinctBy { it.second }
                .filter { it.second in quarterStarts }
                .forEach { (row, _) ->
                    drawHizbMark(amiri, marginX, row.top + layout.lineHeight / 2, markSize, palette.gold)
                }
            layout.lines.forEach { row ->
                val center = row.top + layout.lineHeight / 2
                when (val line = row.line) {
                    is MadaniLine.Text -> {
                        // A line too wide for the page is drawn scaled down, rather than laid out again at
                        // its own size, which would lay out every word on the page again for one line.
                        val textSize = layout.textSize
                        val baseline = page.font.centeredBaseline(textSize * row.scale, center)
                        row.words.forEach { placed ->
                            val word = placed.word
                            if (recall != null && !word.marker && recall.isHidden(word.ref)) {
                                val right = placed.x + glyphs.width(word.glyphs, textSize) * row.scale
                                drawHiddenWord(
                                    placed.x, row.top, right, row.top + layout.lineHeight,
                                    word.ref == nextHidden, palette
                                )
                            } else {
                                glyphs.draw(
                                    this, word.glyphs, textSize, placed.x, baseline,
                                    if (word.marker) palette.gold else palette.ink, row.scale
                                )
                                recall?.marks?.get(word.ref)?.let { mark ->
                                    val right = placed.x + glyphs.width(word.glyphs, textSize) * row.scale
                                    drawWordMark(placed.x, row.top, right, row.top + layout.lineHeight, mark, palette)
                                }
                            }
                        }
                    }
                    // Amiri's line metrics are far taller than these short lines, so center the drawn letters instead.
                    is MadaniLine.Heading -> drawSurahHeading(
                        amiri, surahTitles.getValue(line.surah), layout.edge, size.width - layout.edge,
                        center, layout.lineHeight, layout.textSize, palette
                    )
                    MadaniLine.Basmala -> drawBasmala(
                        amiri, quran.verses.getValue(1).first().text, size.width / 2, center,
                        layout.lineHeight, layout.textSize, size.width - layout.edge * 2, palette
                    )
                }
            }
        }
        PageReadingOverlay(readingNodes, page, quran, selectedAyah, recall, order, nextAyah, { word ->
            val bounds = layout.lines.firstNotNullOf { row -> row.words.firstOrNull { it.word == word } }.bounds
            showWord(word, placement[0]?.inWindow(bounds) ?: bounds)
        }, Modifier.matchParentSize())
    }
}

/** [bounds] in this layout's coordinates, moved into the window's. */
internal fun LayoutCoordinates.inWindow(bounds: Rect): Rect =
    Rect(localToWindow(bounds.topLeft), localToWindow(bounds.bottomRight))
