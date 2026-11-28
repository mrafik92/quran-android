package io.github.mrafik92.quran

import androidx.compose.foundation.background
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.core.content.res.ResourcesCompat
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.intl.LocaleList
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.text
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

/**
 * Side padding of a Madani page: room for the selection cue on one side and the hizb marks on the outer side, and
 * no more, since the page's text size is set by the width left for it.
 */
internal val MushafPagePadding = 7.dp
private val HeaderGap = 6.dp

private val PauseMarkSpace = Regex(" (?=[\u06D6-\u06DC])")
private val ArabicPageDigits = VisualTransformation { text ->
    TransformedText(AnnotatedString(arabicDigits(text.text)), OffsetMapping.Identity)
}

@Composable
internal fun MushafReader(
    quran: Quran,
    initialPage: Int,
    selectedAyah: VerseKey?,
    followAyah: VerseKey?,
    shadedPassages: Set<VerseKey>,
    tajweed: Boolean,
    onPage: (Int) -> Unit,
    onAyah: (VerseKey) -> Unit,
    onSurahIndex: (Int) -> Unit,
    zoom: Float?,
    onZoom: (Float) -> Unit,
    onWord: () -> Unit,
    onBack: () -> Unit,
    recall: RecallPractice? = null,
    actions: @Composable RowScope.() -> Unit
) {
    val pager = rememberPagerState(initialPage = initialPage) { quran.pages.size }
    val scope = rememberCoroutineScope()
    var showPagePicker by rememberSaveable { mutableStateOf(false) }
    val onPageChanged by rememberUpdatedState(onPage)
    LaunchedEffect(pager) {
        snapshotFlow { pager.settledPage }.collect { onPageChanged(it) }
    }
    // Turn the page with the reciter only when a new ayah starts and the reader is still on the page
    // the reciter just left. Opening the reader, pausing, or browsing elsewhere never pulls the page back.
    val reciting by rememberUpdatedState(followAyah)
    LaunchedEffect(pager) {
        var previous = reciting
        snapshotFlow { reciting }.collect { current ->
            val last = previous
            previous = current
            if (current == null || last == null || current == last) return@collect
            val from = quran.pageIndex(last)
            val to = quran.pageIndex(current)
            if (from != to && pager.settledPage == from) pager.animateScrollToPage(to)
        }
    }
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        Column(Modifier.fillMaxSize().background(MushafPaper)) {
            // One fixed row names the place in the mushaf. It follows the page as it turns.
            PageHeader(quran, pager.currentPage, onBack, onSurahIndex, { showPagePicker = true }, actions)
            val zoomBy by rememberUpdatedState(onZoom)
            // In large-text mode, two fingers resize the text. The gesture is taken before the pager and the
            // page scroll see it, so one-finger swipes and scrolling keep working.
            val pinch = if (zoom == null) Modifier else Modifier.pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    do {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        if (event.changes.count { it.pressed } >= 2) {
                            val change = event.calculateZoom()
                            if (change != 1f) zoomBy(change)
                            event.changes.forEach { it.consume() }
                        }
                    } while (event.changes.any { it.pressed })
                }
            }
            HorizontalPager(
                state = pager,
                modifier = Modifier.weight(1f).fillMaxWidth().then(pinch),
                verticalAlignment = Alignment.Top
            ) { index ->
                MushafPage(quran, index, selectedAyah, shadedPassages, tajweed, zoom, recall, onAyah, onWord)
            }
        }
    }
    if (showPagePicker) {
        // Open with the current page selected so typing replaces it, and accept Arabic-Indic digits too.
        var query by rememberSaveable(stateSaver = TextFieldValue.Saver) {
            val current = (pager.settledPage + 1).toString()
            mutableStateOf(TextFieldValue(current, TextRange(0, current.length)))
        }
        val target = pageNumberOrNull(query.text, quran.pages.size)
        val go = {
            if (target != null) {
                scope.launch { pager.scrollToPage(target - 1) }
                showPagePicker = false
            }
        }
        val focus = remember { FocusRequester() }
        AlertDialog(
            onDismissRequest = { showPagePicker = false },
            title = { Text(stringResource(R.string.go_to_page)) },
            text = {
                val keyboard = LocalSoftwareKeyboardController.current
                LaunchedEffect(Unit) {
                    focus.requestFocus()
                    keyboard?.show()
                }
                OutlinedTextField(
                    value = query,
                    onValueChange = { value ->
                        val digits = westernDigits(value.text)
                        if (digits.length <= 3) {
                            query = if (digits.length == value.text.length) value.copy(text = digits)
                            else TextFieldValue(digits, TextRange(digits.length))
                        }
                    },
                    modifier = Modifier.focusRequester(focus).onKeyEvent { event ->
                        // A hardware Enter jumps like the keyboard's Go key.
                        val enter = event.key == Key.Enter || event.key == Key.NumPadEnter
                        if (enter && event.type == KeyEventType.KeyUp) go()
                        enter
                    },
                    label = { Text(stringResource(R.string.page_range, arabicNumber(1), arabicNumber(quran.pages.size))) },
                    singleLine = true,
                    visualTransformation = ArabicPageDigits,
                    textStyle = LocalTextStyle.current.copy(textDirection = TextDirection.Ltr, textAlign = TextAlign.Right),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Go),
                    keyboardActions = KeyboardActions(onGo = { go() })
                )
            },
            confirmButton = {
                TextButton(enabled = target != null, onClick = go) { Text(stringResource(R.string.go)) }
            },
            dismissButton = {
                TextButton(onClick = { showPagePicker = false }) { Text(stringResource(R.string.cancel)) }
            }
        )
    }
}

@Composable
private fun MushafPage(
    quran: Quran,
    index: Int,
    selectedAyah: VerseKey?,
    shadedPassages: Set<VerseKey>,
    tajweed: Boolean,
    zoom: Float?,
    recall: RecallPractice?,
    onAyah: (VerseKey) -> Unit,
    onWord: () -> Unit
) {
    val verses = quran.pages[index]
    // Hidden words already cover the page with slots, so recall practice leaves the passage shading out.
    val shading = if (recall != null) emptySet() else shadedPassages
    val quarterStarts = remember(verses, quran) { verses.map { it.key }.filter { quran.quarterIndex(it) != null }.toSet() }
    val madani = rememberMadaniPage(index + 1, tajweed)
    if (madani != null) {
        var pressedWord by remember(madani) { mutableStateOf<PressedWord?>(null) }
        val showWord = { word: MadaniWord, anchor: Rect ->
            pressedWord = PressedWord(word, madani.font, anchor)
            onWord()
        }
        Column(Modifier.fillMaxSize().padding(horizontal = MushafPagePadding)) {
            if (zoom != null) {
                ZoomedMadaniPage(
                    madani, quran, selectedAyah, shading, zoom, pressedWord?.word, recall, onAyah, showWord,
                    Modifier.weight(1f).fillMaxWidth()
                )
            } else {
                MadaniPageBody(
                    madani, quran, selectedAyah, shading, quarterStarts,
                    // The mushaf opens right to left, so odd pages sit on the right with their outer margin on the right.
                    outerMarginRight = index % 2 == 0,
                    pressedWord?.word, recall, onAyah, showWord,
                    // A little air under the header, so a shaded or selected first line never touches it.
                    Modifier.weight(1f).fillMaxWidth().padding(top = HeaderGap)
                )
            }
            if (recall != null) {
                val order = remember(madani) { madani.recallOrder() }
                RecallBar(recall, order)
            }
        }
        pressedWord?.let { pressed ->
            WordMeaningDialog(pressed, quran.surahs[pressed.word.key.surah - 1]) { pressedWord = null }
        }
        return
    }
    val sections = remember(verses) { verses.groupBy { it.key.surah } }
    val order = remember(verses) { fallbackRecallOrder(verses) }
    val practice by rememberUpdatedState(recall)
    val selectAyah by rememberUpdatedState(onAyah)
    val tapAyah = { key: VerseKey ->
        val recalling = practice
        if (recalling?.tapReveals == true) recalling.revealNext(order) else selectAyah(key)
    }
    Column(Modifier.fillMaxSize()) {
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)
        ) {
            sections.forEach { (surah, entries) ->
                val fontSize = 26.sp * (zoom ?: 1f)
                val verseStyle = TextStyle(
                    color = MushafInk,
                    fontFamily = QuranCalligraphy,
                    fontSize = fontSize,
                    lineHeight = fontSize * QuranLineHeight,
                    lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None),
                    textAlign = TextAlign.Justify,
                    textDirection = TextDirection.Rtl,
                    // Read the ayat with an Arabic voice whatever the system language.
                    localeList = LocaleList("ar")
                )
                val palette = LocalMushafPalette.current
                if (entries.first().key.ayah == 1) {
                    var titleWidth by remember(surah) { mutableFloatStateOf(0f) }
                    val context = LocalContext.current
                    val amiri = remember(context) { ResourcesCompat.getFont(context, R.font.amiri_quran) }
                    Text(
                        stringResource(R.string.surah_title, quran.surahs[surah - 1].arabic),
                        Modifier.fillMaxWidth().padding(vertical = 6.dp)
                            .drawBehind {
                                drawIntoCanvas {
                                    drawSurahFrame(it.nativeCanvas, 0f, 0f, size.width, size.height, titleWidth, amiri, palette)
                                }
                            }
                            .padding(vertical = 4.dp),
                        color = MushafInk,
                        textAlign = TextAlign.Center,
                        fontFamily = QuranCalligraphy,
                        fontSize = 22.sp,
                        onTextLayout = { titleWidth = it.getLineRight(0) - it.getLineLeft(0) }
                    )
                }
                if (entries.first().key.hasStandaloneBasmala) {
                    Text(
                        quran.verses.getValue(1).first().text,
                        Modifier.fillMaxWidth(),
                        style = verseStyle.copy(textAlign = TextAlign.Center)
                    )
                }
                val section = remember(entries, quarterStarts, palette) {
                    fallbackSection(entries, quarterStarts, palette) { tapAyah(it) }
                }
                val revealed = recall?.revealed
                val nextHidden = recall?.nextHidden(order)
                // Hidden words keep their place in the text but are drawn transparent, over a blank slot.
                val shown = remember(section, revealed) {
                    if (revealed == null) section.text else buildAnnotatedString {
                        append(section.text)
                        section.words.forEach { (ref, range) ->
                            if (ref !in revealed) addStyle(SpanStyle(color = Color.Transparent), range.first, range.last + 1)
                        }
                    }
                }
                val spoken = if (recall == null) null else entries.map { verse ->
                    val words = order.filter { it.key == verse.key }
                    val hidden = words.filter { recall.isHidden(it) }
                    if (hidden.isEmpty()) stringResource(R.string.ayah_reading, arabicNumber(verse.key.ayah), verse.text)
                    else recallAyahLabel(verse.key, verse.text, words, hidden)
                }.joinToString(ArabicSeparator)
                val revealNextLabel = stringResource(R.string.reveal_next_word_action)
                var layout by remember(section) { mutableStateOf<TextLayoutResult?>(null) }
                val bands = remember(layout) { layout?.let { fallbackHighlightBands(section.ayat, it) }.orEmpty() }
                val slots = remember(layout, revealed != null) {
                    if (revealed == null) emptyList() else layout?.let { fallbackWordBounds(section.words, it) }.orEmpty()
                }
                val highlight = rememberAyahHighlight(bands, selectedAyah)
                Text(
                    shown,
                    Modifier.fillMaxWidth().padding(bottom = 12.dp)
                        // Paint the selection and passage shading behind the whole section, so no line's background
                        // covers the marks of the line above or below it.
                        .drawBehind {
                            drawMushafHighlights(bands, highlight.value, shading, palette, fill = recall == null)
                            slots.forEach { (ref, bounds) ->
                                if (revealed != null && ref !in revealed) {
                                    drawHiddenWord(bounds.left, bounds.top, bounds.right, bounds.bottom, ref == nextHidden, palette)
                                } else {
                                    recall?.marks?.get(ref)?.let { drawWordMark(bounds.left, bounds.top, bounds.right, bounds.bottom, it, palette) }
                                }
                            }
                        }
                        // Read only what the page shows.
                        .then(if (spoken == null) Modifier else Modifier.clearAndSetSemantics {
                            text = arabicSpeech(spoken)
                            if (recall?.tapReveals == true) onClick(revealNextLabel) { recall.revealNext(order); true }
                        }),
                    onTextLayout = { layout = it },
                    style = verseStyle
                )
            }
        }
        if (recall != null) RecallBar(recall, order, Modifier.padding(horizontal = 16.dp))
    }
}

/** Tanzil's text of an ayah split into the pieces the text page draws, each pause mark kept beside its word. */
private fun fallbackPieces(text: String) = text.replace(PauseMarkSpace, "\u202F").split(' ').filter { it.isNotEmpty() }

/** The text page's words in reading order. Pause, hizb and sajda marks standing alone always stay visible. */
internal fun fallbackRecallOrder(verses: List<Verse>): List<WordRef> = verses.flatMap { verse ->
    fallbackPieces(verse.text).filterNot(::isStandaloneMark).mapIndexed { index, _ -> WordRef(verse.key, index + 1) }
}

/** A text page section, with each ayah's characters and each word's characters for recall practice. */
private class FallbackSection(val text: AnnotatedString, val ayat: List<AyahRange>, val words: List<Pair<WordRef, IntRange>>)

private fun fallbackSection(
    entries: List<Verse>,
    quarterStarts: Set<VerseKey>,
    palette: MushafPalette,
    onAyah: (VerseKey) -> Unit
): FallbackSection {
    val ayat = mutableListOf<AyahRange>()
    val words = mutableListOf<Pair<WordRef, IntRange>>()
    val text = buildAnnotatedString {
        entries.forEachIndexed { position, verse ->
            if (position > 0) append(' ')
            val start = length
            if (verse.key in quarterStarts) {
                withStyle(SpanStyle(color = palette.gold)) { append("۞\u00A0") }
            }
            withLink(LinkAnnotation.Clickable(tag = verse.key.toString()) { onAyah(verse.key) }) {
                // Keep each pause mark beside its word, so justification can't push it to the far end of a line.
                var wordNumber = 0
                fallbackPieces(verse.text).forEachIndexed { piece, word ->
                    if (piece > 0) append(' ')
                    if (!isStandaloneMark(word)) words += WordRef(verse.key, ++wordNumber) to (length until length + word.length)
                    append(word)
                }
                append('\u00A0')
                withStyle(SpanStyle(color = palette.gold, fontSize = 19.sp)) {
                    append("﴿${arabicNumber(verse.key.ayah)}﴾")
                }
            }
            ayat += AyahRange(verse.key, start, length)
        }
    }
    return FallbackSection(text, ayat, words)
}

/** Where each word sits in the laid-out text, from its first glyph to its last on the line that holds it. */
private fun fallbackWordBounds(words: List<Pair<WordRef, IntRange>>, layout: TextLayoutResult): List<Pair<WordRef, Rect>> {
    val text = layout.layoutInput.text.text
    val boxes = layout.multiParagraph.fillBoundingBoxes(TextRange(0, text.length), FloatArray(text.length * 4), 0)
    return words.filter { (_, range) -> range.last < text.length }.map { (ref, range) ->
        val line = layout.getLineForOffset(range.first)
        ref to Rect(
            range.minOf { boxes[it * 4] }, layout.getLineTop(line),
            range.maxOf { boxes[it * 4 + 2] }, layout.getLineBottom(line)
        )
    }
}

private fun fallbackHighlightBands(ayat: List<AyahRange>, layout: TextLayoutResult): List<SelectionArea> {
    val text = layout.layoutInput.text.text
    // Measure character by character: a range's selection path misplaces the ayah numbers, which run left to right.
    val boxes = layout.multiParagraph.fillBoundingBoxes(TextRange(0, text.length), FloatArray(text.length * 4), 0)
    val lines = (0 until layout.lineCount).map { layout.getLineStart(it) until layout.getLineEnd(it) }
    val areas = ayahLineAreas(ayat, lines) { line, start, end ->
        val ink = (start until end).filterNot { text[it].isWhitespace() }
        if (ink.isEmpty()) return@ayahLineAreas null
        Rect(
            ink.minOf { boxes[it * 4] }, layout.getLineTop(line),
            ink.maxOf { boxes[it * 4 + 2] }, layout.getLineBottom(line)
        )
    }
    return fullWidthHighlightBands(joinAdjacentAreas(areas), layout.size.width.toFloat())
}

/**
 * The reader's one row of chrome, for the page now in view: Back to the index, the surah name, which opens the
 * surah list at that surah, the juz or the hizb division that starts on this page, the page number, which opens
 * Go to page, and [actions].
 */
@Composable
private fun PageHeader(
    quran: Quran,
    index: Int,
    onBack: () -> Unit,
    onSurah: (Int) -> Unit,
    onPagePicker: () -> Unit,
    actions: @Composable RowScope.() -> Unit
) {
    val verses = quran.pages[index]
    val first = verses.first().key
    val juz = quran.juzStarts.indexOfLast {
        it.surah < first.surah || (it.surah == first.surah && it.ayah <= first.ayah)
    } + 1
    // A hizb division names the place more exactly than its juz, so it takes the juz label's spot where one starts.
    val quarter = verses.mapNotNull { quran.quarterLabel(it.key) }.joinToString(ArabicSeparator).ifEmpty { null }
    val juzLabel = stringResource(R.string.juz_number, arabicNumber(juz))
    val page = arabicNumber(index + 1)
    val pageDescription = arabicList(quarter ?: juzLabel, stringResource(R.string.open_page_picker, page))
    ReaderBar(onBack) {
        PlaceLabel(
            Modifier.weight(1f),
            name = {
                Text(
                    quran.surahs[first.surah - 1].arabic,
                    Modifier.clip(RoundedCornerShape(12.dp))
                        .clickable(onClickLabel = stringResource(R.string.open_surah_list), role = Role.Button) { onSurah(first.surah) }
                        .heightIn(min = ReaderControlSize).wrapContentHeight()
                        .padding(horizontal = 8.dp),
                    color = MushafGold,
                    fontSize = 18.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            },
            // A hizb division is long, so a narrow row falls back to the juz, and then to the name alone.
            divisions = buildList<@Composable () -> Unit> {
                if (quarter != null) add {
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                        HizbMarkIcon(Modifier.size(with(LocalDensity.current) { 13.sp.toDp() }))
                        Text(quarter, color = MushafGold, fontSize = 14.sp, maxLines = 1)
                    }
                }
                add { Text(juzLabel, color = MushafGold, fontSize = 14.sp, maxLines = 1) }
            }
        )
        Box(
            Modifier.clip(RoundedCornerShape(12.dp))
                .clickable(onClickLabel = stringResource(R.string.go_to_page), role = Role.Button) { onPagePicker() }
                .heightIn(min = ReaderControlSize)
                .padding(horizontal = 8.dp)
                .semantics { contentDescription = pageDescription },
            contentAlignment = Alignment.Center
        ) {
            Text(
                page,
                Modifier.background(MaterialTheme.colorScheme.surfaceContainerHigh, CircleShape)
                    .padding(horizontal = 12.dp, vertical = 2.dp),
                color = MushafGold,
                fontSize = 14.sp,
                maxLines = 1
            )
        }
        actions()
    }
}

/**
 * The place in the mushaf: [name] at the start and, at the end, the first of [divisions] that fits whole beside it.
 * The name is never shortened to make room for a division. TalkBack hears the division from the page number.
 */
@Composable
private fun PlaceLabel(modifier: Modifier, name: @Composable () -> Unit, divisions: List<@Composable () -> Unit>) {
    Layout(
        content = {
            name()
            divisions.forEach { division -> Box(Modifier.clearAndSetSemantics {}) { division() } }
        },
        modifier = modifier
    ) { measurables, constraints ->
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val title = measurables.first().measure(loose)
        val room = constraints.maxWidth - title.width
        val division = measurables.drop(1).firstOrNull { it.maxIntrinsicWidth(constraints.maxHeight) <= room }?.measure(loose)
        val height = maxOf(title.height, division?.height ?: 0, constraints.minHeight)
        layout(constraints.maxWidth, height) {
            title.placeRelative(0, (height - title.height) / 2)
            division?.placeRelative(constraints.maxWidth - division.width, (height - division.height) / 2)
        }
    }
}
