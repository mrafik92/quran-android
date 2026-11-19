package io.github.mrafik92.quran

import android.graphics.Paint
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Landscape reading: one ayah per screen, in the Madani page calligraphy when the local assets are present.
 * Swiping moves between ayat across the whole Quran, and the view follows the reciter like the page reader.
 */
@Composable
fun AyahReader(
    quran: Quran,
    initial: VerseKey,
    followAyah: VerseKey?,
    tajweed: Boolean,
    onAyahShown: (VerseKey) -> Unit,
    onAyah: (VerseKey) -> Unit,
    onSurahIndex: (Int) -> Unit
) {
    val keys = remember(quran) { (1..quran.surahs.size).flatMap { quran.verses.getValue(it) }.map { it.key } }
    val positions = remember(keys) { keys.withIndex().associate { (index, key) -> key to index } }
    val pager = rememberPagerState(initialPage = positions.getValue(initial)) { keys.size }
    val shown by rememberUpdatedState(onAyahShown)
    LaunchedEffect(pager) {
        snapshotFlow { pager.settledPage }.collect { shown(keys[it]) }
    }
    // Same rule as the page reader: advance with the reciter only if the reader is still on the ayah it just left.
    val reciting by rememberUpdatedState(followAyah)
    LaunchedEffect(pager) {
        var previous = reciting
        snapshotFlow { reciting }.collect { current ->
            val last = previous
            previous = current
            if (current == null || last == null || current == last) return@collect
            if (keys[pager.settledPage] == last) pager.animateScrollToPage(positions.getValue(current))
        }
    }
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        HorizontalPager(pager, Modifier.fillMaxSize().background(MushafPaper)) { index ->
            AyahPage(quran, keys[index], tajweed, onAyah, onSurahIndex)
        }
    }
}

@Composable
private fun AyahPage(
    quran: Quran,
    key: VerseKey,
    tajweed: Boolean,
    onAyah: (VerseKey) -> Unit,
    onSurahIndex: (Int) -> Unit
) {
    val verse = quran.verses.getValue(key.surah)[key.ayah - 1]
    val selectAyah by rememberUpdatedState(onAyah)
    Column(
        Modifier.fillMaxSize()
            .clickable(onClickLabel = stringResource(R.string.open_ayah_options)) { selectAyah(key) }
            .padding(horizontal = 28.dp, vertical = 8.dp)
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(
                stringResource(R.string.surah_ayah, quran.surahs[key.surah - 1].arabic, arabicNumber(key.ayah)),
                Modifier.clickable(onClickLabel = stringResource(R.string.open_surah_list)) { onSurahIndex(key.surah) },
                color = MushafGold,
                fontSize = 15.sp
            )
            quran.quarterLabel(key)?.let { Text("۞ $it", color = MushafGold, fontSize = 15.sp) }
        }
        Box(
            Modifier.weight(1f).fillMaxWidth().semantics { contentDescription = verse.text },
            contentAlignment = Alignment.Center
        ) {
            // An ayah can run onto the next page, whose words use that page's font.
            val page = quran.pageIndex(key) + 1
            val first = rememberMadaniPage(page, tajweed)
            val next = if (page < quran.pages.size) rememberMadaniPage(page + 1, tajweed) else null
            val words = remember(first, next, key) {
                if (first == null || (page < quran.pages.size && next == null)) null
                else listOfNotNull(first, next).flatMap { source ->
                    source.lines.filterIsInstance<MadaniLine.Text>()
                        .flatMap { it.words }
                        .filter { it.key == key }
                        .map { it to source }
                }.takeIf { it.isNotEmpty() }
            }
            if (words != null) {
                var pressedWord by remember(key) { mutableStateOf<MadaniWord?>(null) }
                MadaniAyah(words, onAyah = { selectAyah(key) }, onWord = { pressedWord = it })
                pressedWord?.let { word ->
                    WordMeaningDialog(word, quran.surahs[word.key.surah - 1]) { pressedWord = null }
                }
            } else if (first == null) {
                Text(
                    "${verse.text} ﴿${arabicNumber(key.ayah)}﴾",
                    Modifier.verticalScroll(rememberScrollState()),
                    color = MushafInk,
                    fontFamily = QuranCalligraphy,
                    fontSize = 34.sp,
                    lineHeight = 34.sp * QuranLineHeight,
                    textAlign = TextAlign.Center
                )
            }
        }
    }
}

private data class PlacedRun(val word: MadaniWord, val paint: Paint, val x: Float, val width: Float, val line: Int)

@Composable
private fun MadaniAyah(
    words: List<Pair<MadaniWord, MadaniPage>>,
    onAyah: () -> Unit,
    onWord: (MadaniWord) -> Unit
) {
    val selectAyah by rememberUpdatedState(onAyah)
    val showWord by rememberUpdatedState(onWord)
    val density = LocalDensity.current
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        val width = with(density) { maxWidth.toPx() }
        val height = with(density) { maxHeight.toPx() }
        val minimum = with(density) { 22.sp.toPx() }
        val palette = LocalMushafPalette.current
        val layout = remember(words, width, height, minimum, palette) {
            layoutAyah(words, width, height, height / 4.2f, minimum, palette)
        }
        val scrolls = layout.height > height
        Canvas(
            Modifier.fillMaxWidth()
                .then(if (scrolls) Modifier.verticalScroll(rememberScrollState()) else Modifier)
                .height(with(density) { layout.height.toDp() })
                .pointerInput(layout) {
                    detectTapGestures(
                        onTap = { selectAyah() },
                        onLongPress = { point ->
                            val line = (point.y / layout.lineHeight).toInt()
                            layout.runs.firstOrNull {
                                it.line == line && !it.word.marker && point.x >= it.x && point.x < it.x + it.width
                            }?.let { showWord(it.word) }
                        }
                    )
                }
        ) {
            drawAyah(layout)
        }
    }
}

@Composable
internal fun StudyAyahCalligraphy(
    verse: Verse, page: Int, tajweed: Boolean, modifier: Modifier = Modifier, fontSize: TextUnit = 27.sp
) {
    val source = rememberMadaniPage(page, tajweed)
    val words = remember(source, verse.key) {
        source?.lines?.filterIsInstance<MadaniLine.Text>()
            ?.flatMap { line -> line.words.filter { it.key == verse.key } }
            ?.takeIf { it.firstOrNull()?.position == 1 && it.lastOrNull()?.marker == true }
            ?.map { it to source }
    }
    if (words == null) {
        Text(
            verse.text,
            modifier.fillMaxWidth(),
            style = TextStyle(
                color = MushafInk,
                fontFamily = QuranCalligraphy,
                fontSize = fontSize,
                lineHeight = fontSize * QuranLineHeight,
                lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None),
                textAlign = TextAlign.Right,
                textDirection = TextDirection.Rtl
            )
        )
        return
    }
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val density = LocalDensity.current
        val width = with(density) { maxWidth.toPx() }
        val size = with(density) { fontSize.toPx() }
        val palette = LocalMushafPalette.current
        val layout = remember(words, width, size, palette) {
            layoutAyah(words, width, Float.POSITIVE_INFINITY, size, size, palette)
        }
        Canvas(
            Modifier.fillMaxWidth().height(with(density) { layout.height.toDp() })
                .semantics { contentDescription = verse.text }
        ) {
            drawAyah(layout)
        }
    }
}

private fun DrawScope.drawAyah(layout: AyahLayout) {
    drawIntoCanvas { canvas ->
        layout.runs.forEach { run ->
            val center = layout.lineHeight * (run.line + 0.5f)
            val baseline = center - (run.paint.ascent() + run.paint.descent()) / 2
            canvas.nativeCanvas.drawText(run.word.glyphs, run.x, baseline, run.paint)
        }
    }
}

private class AyahLayout(val runs: List<PlacedRun>, val lineHeight: Float, val height: Float)

/** Picks the largest text size whose wrapped lines fit the screen, down to [minimum], then wraps right to left. */
private fun layoutAyah(
    words: List<Pair<MadaniWord, MadaniPage>>,
    width: Float,
    height: Float,
    preferredSize: Float,
    minimum: Float,
    palette: MushafPalette
): AyahLayout {
    val paints = words.map { it.second }.distinct().associateWith { source ->
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = source.font
            textSize = 100f
        }
    }
    val unitWidths = words.map { (word, source) -> paints.getValue(source).measureText(word.glyphs) / 100f }
    fun wrap(size: Float): List<List<Int>> {
        val gap = size * 0.3f
        val lines = mutableListOf(mutableListOf<Int>())
        var used = 0f
        unitWidths.forEachIndexed { index, unit ->
            val wordWidth = unit * size
            val needed = if (lines.last().isEmpty()) wordWidth else used + gap + wordWidth
            if (lines.last().isNotEmpty() && needed > width) {
                lines += mutableListOf(index)
                used = wordWidth
            } else {
                lines.last() += index
                used = needed
            }
        }
        return lines
    }
    // Short ayat stop at about two comfortable lines' worth of height instead of filling the screen.
    val widthLimit = width / unitWidths.max()
    val minSize = minOf(minimum, widthLimit)
    var size = minOf(preferredSize, widthLimit)
    var lines = wrap(size)
    while (size > minSize && lines.size * size * 1.7f > height) {
        size = maxOf(minSize, size * 0.94f)
        lines = wrap(size)
    }
    val lineHeight = size * 1.7f
    paints.values.forEach { it.textSize = size }
    val gap = size * 0.3f
    val totalHeight = lines.size * lineHeight
    val runs = lines.flatMapIndexed { lineNumber, line ->
        val lineWidth = line.sumOf { (unitWidths[it] * size).toDouble() }.toFloat() + gap * (line.size - 1)
        var right = (width + lineWidth) / 2
        line.map { index ->
            val (word, source) = words[index]
            val wordWidth = unitWidths[index] * size
            val paint = Paint(paints.getValue(source)).apply {
                color = (if (word.marker) palette.gold else palette.ink).toArgb()
            }
            PlacedRun(word, paint, right - wordWidth, wordWidth, lineNumber).also { right -= wordWidth + gap }
        }
    }
    return AyahLayout(runs, lineHeight, totalHeight)
}
