package io.github.mrafik92.quran

import android.graphics.Paint
import android.view.accessibility.AccessibilityManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

/** How long the landscape controls stay up after the last touch, before accessibility settings stretch it. */
private const val ControlsTimeoutMillis = 4000L

/**
 * Landscape reading: one ayah per screen, in the Madani page calligraphy when the local assets are present.
 * Swiping moves between ayat across the whole Quran, and the view follows the reciter like the page reader.
 *
 * A tap shows [toolbar] over the top of the screen and another tap hides it. It also hides itself a few seconds
 * after the last touch, but not while a dialog or sheet from it is open. While a repeat range is being chosen
 * ([choosingRange]), a tap picks the ayah instead. Long-pressing a word still opens its meaning.
 */
@Composable
fun AyahReader(
    quran: Quran,
    initial: VerseKey,
    followAyah: VerseKey?,
    recitingAyah: VerseKey?,
    tajweed: Boolean,
    choosingRange: Boolean,
    onAyahShown: (VerseKey) -> Unit,
    onAyah: (VerseKey) -> Unit,
    onSurahIndex: (Int) -> Unit,
    toolbar: @Composable () -> Unit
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
    // Shown on arrival so readers see where the controls went, then tucked away.
    var controlsVisible by remember { mutableStateOf(true) }
    var touches by remember { mutableIntStateOf(0) }
    // A dialog or the ayah sheet takes window focus; keep the toolbar (and the dialog it owns) until it closes.
    val focused = LocalWindowInfo.current.isWindowFocused
    val timeout = LocalAccessibilityManager.current?.calculateRecommendedTimeoutMillis(
        ControlsTimeoutMillis, containsIcons = true, containsText = true, containsControls = true
    ) ?: ControlsTimeoutMillis
    // A screen reader user moves through the toolbar one control at a time, so it stays until they tap again.
    val context = LocalContext.current
    val exploring = remember(context) {
        context.getSystemService(AccessibilityManager::class.java)?.isTouchExplorationEnabled == true
    }
    LaunchedEffect(controlsVisible, touches, focused, timeout) {
        if (controlsVisible && focused && !exploring) {
            delay(timeout)
            controlsVisible = false
        }
    }
    Box(Modifier.fillMaxSize().background(MushafPaper)) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
            HorizontalPager(pager, Modifier.fillMaxSize()) { index ->
                val key = keys[index]
                AyahPage(
                    quran, key, tajweed,
                    reciting = key == recitingAyah,
                    choosingRange = choosingRange,
                    controlsVisible = controlsVisible,
                    onTap = { if (choosingRange) onAyah(key) else controlsVisible = !controlsVisible },
                    onAyah = onAyah,
                    onSurahIndex = onSurahIndex
                )
            }
        }
        AnimatedVisibility(
            controlsVisible,
            Modifier.align(Alignment.TopCenter),
            enter = fadeIn() + slideInVertically { -it },
            exit = fadeOut() + slideOutVertically { -it }
        ) {
            Surface(
                Modifier.fillMaxWidth().pointerInput(Unit) {
                    // Any touch on the toolbar restarts the hide timer, without taking the touch from its buttons.
                    awaitPointerEventScope {
                        while (true) {
                            awaitPointerEvent(PointerEventPass.Initial)
                            touches++
                        }
                    }
                },
                color = MushafPaper,
                shadowElevation = 3.dp
            ) {
                Box(Modifier.windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top))) {
                    toolbar()
                }
            }
        }
    }
}

@Composable
private fun AyahPage(
    quran: Quran,
    key: VerseKey,
    tajweed: Boolean,
    reciting: Boolean,
    choosingRange: Boolean,
    controlsVisible: Boolean,
    onTap: () -> Unit,
    onAyah: (VerseKey) -> Unit,
    onSurahIndex: (Int) -> Unit
) {
    val verse = quran.verses.getValue(key.surah)[key.ayah - 1]
    val surahName = quran.surahs[key.surah - 1].arabic
    val tap by rememberUpdatedState(onTap)
    val selectAyah by rememberUpdatedState(onAyah)
    val tapLabel = when {
        choosingRange -> stringResource(R.string.select_ayah, arabicNumber(key.ayah), surahName)
        controlsVisible -> stringResource(R.string.hide_reader_controls)
        else -> stringResource(R.string.show_reader_controls)
    }
    val optionsLabel = stringResource(R.string.open_ayah_options)
    val recitingLabel = stringResource(R.string.ayah_reciting)
    val palette = LocalMushafPalette.current
    val mark by animateFloatAsState(if (reciting) 1f else 0f, label = "reciting")
    Column(
        Modifier.fillMaxSize()
            .clickable(onClickLabel = tapLabel) { tap() }
            .semantics {
                customActions = listOf(CustomAccessibilityAction(optionsLabel) { selectAyah(key); true })
            }
            // Keep the header and text clear of a camera cutout at either side.
            .windowInsetsPadding(WindowInsets.displayCutout.union(WindowInsets(28.dp, 8.dp, 28.dp, 8.dp)))
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(
                stringResource(R.string.surah_ayah, surahName, arabicNumber(key.ayah)),
                Modifier.clickable(onClickLabel = stringResource(R.string.open_surah_list)) { onSurahIndex(key.surah) },
                color = MushafGold,
                fontSize = 15.sp
            )
            quran.quarterLabel(key)?.let { Text("۞ $it", color = MushafGold, fontSize = 15.sp) }
        }
        Box(
            Modifier.weight(1f).fillMaxWidth().semantics {
                contentDescription = verse.text
                if (reciting) stateDescription = recitingLabel
            },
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
                var pressedWord by remember(key) { mutableStateOf<PressedWord?>(null) }
                MadaniAyah(words, mark, pressedWord?.word, onTap = { tap() }, onWord = { word, anchor ->
                    pressedWord = PressedWord(word, words.first { it.first == word }.second.font, anchor)
                })
                pressedWord?.let { pressed ->
                    WordMeaningDialog(pressed, quran.surahs[pressed.word.key.surah - 1]) { pressedWord = null }
                }
            } else if (first == null) {
                Text(
                    "${verse.text} ﴿${arabicNumber(key.ayah)}﴾",
                    Modifier.verticalScroll(rememberScrollState()).fillMaxWidth().recitingMark(mark, palette),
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

/**
 * Marks the ayah being recited the way the page reader does: the selection fill behind the text and the
 * high-contrast cue just outside its right (reading-start) edge, faded in by [amount].
 */
private fun Modifier.recitingMark(amount: Float, palette: MushafPalette): Modifier =
    if (amount == 0f) this else drawBehind {
        drawRect(palette.selection, alpha = amount)
        val cueWidth = 3.dp.toPx()
        val inset = minOf(3.dp.toPx(), size.height * 0.15f)
        drawRoundRect(
            palette.selectionCue,
            Offset(size.width + 2.dp.toPx(), inset),
            Size(cueWidth, size.height - 2 * inset),
            CornerRadius(cueWidth / 2),
            alpha = amount
        )
    }

private data class PlacedRun(val word: MadaniWord, val paint: Paint, val x: Float, val width: Float, val line: Int)

@Composable
private fun MadaniAyah(
    words: List<Pair<MadaniWord, MadaniPage>>,
    mark: Float,
    pressedWord: MadaniWord?,
    onTap: () -> Unit,
    onWord: (MadaniWord, Rect) -> Unit
) {
    val tap by rememberUpdatedState(onTap)
    val showWord by rememberUpdatedState(onWord)
    val density = LocalDensity.current
    val placement = remember { arrayOfNulls<LayoutCoordinates>(1) }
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
                .recitingMark(mark, palette)
                .onGloballyPositioned { placement[0] = it }
                .pointerInput(layout) {
                    detectTapGestures(
                        onTap = { tap() },
                        onLongPress = { point ->
                            val line = (point.y / layout.lineHeight).toInt()
                            layout.runs.firstOrNull {
                                it.line == line && !it.word.marker && point.x >= it.x && point.x < it.x + it.width
                            }?.let { run ->
                                val bounds = Rect(
                                    run.x, run.line * layout.lineHeight, run.x + run.width, (run.line + 1) * layout.lineHeight
                                )
                                showWord(run.word, placement[0]?.inWindow(bounds) ?: bounds)
                            }
                        }
                    )
                }
        ) {
            layout.runs.firstOrNull { it.word == pressedWord }?.let { run ->
                val top = run.line * layout.lineHeight
                drawPressedWord(run.x, top, run.x + run.width, top + layout.lineHeight, palette)
            }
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
