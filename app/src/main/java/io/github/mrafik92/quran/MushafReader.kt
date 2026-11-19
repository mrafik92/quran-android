package io.github.mrafik92.quran

import androidx.compose.foundation.background
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

private val PageFont = FontFamily(Font(R.font.amiri_quran))

@Composable
fun MushafReader(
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
    onZoom: (Float) -> Unit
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
                modifier = Modifier.weight(1f).then(pinch),
                verticalAlignment = Alignment.Top
            ) { index ->
                // Pages turn by swiping. The page number in each page's heading opens Go to page.
                MushafPage(quran, index, selectedAyah, shadedPassages, tajweed, zoom, onAyah, onSurahIndex) {
                    showPagePicker = true
                }
            }
        }
    }
    if (showPagePicker) {
        var query by rememberSaveable { mutableStateOf((pager.settledPage + 1).toString()) }
        val target = query.toIntOrNull()?.takeIf { it in 1..quran.pages.size }
        AlertDialog(
            onDismissRequest = { showPagePicker = false },
            title = { Text("Go to page") },
            text = {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it.filter(Char::isDigit).take(3) },
                    label = { Text("Page (1–${quran.pages.size})") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                )
            },
            confirmButton = {
                TextButton(enabled = target != null, onClick = {
                    target?.let { page -> scope.launch { pager.scrollToPage(page - 1) } }
                    showPagePicker = false
                }) { Text("Go") }
            },
            dismissButton = {
                TextButton(onClick = { showPagePicker = false }) { Text("Cancel") }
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
    onAyah: (VerseKey) -> Unit,
    onSurahIndex: (Int) -> Unit,
    onPagePicker: () -> Unit
) {
    val verses = quran.pages[index]
    val first = verses.first().key
    val juz = quran.juzStarts.indexOfLast {
        it.surah < first.surah || (it.surah == first.surah && it.ayah <= first.ayah)
    } + 1
    val quarterStarts = remember(verses) { verses.map { it.key }.filter { quran.quarterLabel(it) != null }.toSet() }
    val quarter = quarterStarts.mapNotNull(quran::quarterLabel).joinToString(" · ").ifEmpty { null }
    val madani = rememberMadaniPage(index + 1, tajweed)
    if (madani != null) {
        var pressedWord by remember(madani) { mutableStateOf<MadaniWord?>(null) }
        Column(Modifier.fillMaxSize().padding(horizontal = 12.dp)) {
            PageHeading(quran.surahs[first.surah - 1].arabic, juz, index + 1, quarter, onPagePicker) { onSurahIndex(first.surah) }
            if (zoom != null) {
                ZoomedMadaniPage(
                    madani, quran, selectedAyah, shadedPassages, zoom, onAyah, { pressedWord = it }, Modifier.weight(1f).fillMaxWidth()
                )
            } else {
                MadaniPageBody(
                    madani, quran, selectedAyah, shadedPassages, quarterStarts,
                    // The mushaf opens right to left, so odd pages sit on the right with their outer margin on the right.
                    outerMarginRight = index % 2 == 0,
                    onAyah, { pressedWord = it }, Modifier.weight(1f).fillMaxWidth()
                )
            }
        }
        pressedWord?.let { word ->
            WordMeaningDialog(word, quran.surahs[word.key.surah - 1]) { pressedWord = null }
        }
        return
    }
    val sections = remember(verses) { verses.groupBy { it.key.surah } }
    val selectAyah by rememberUpdatedState(onAyah)
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)
    ) {
        PageHeading(quran.surahs[first.surah - 1].arabic, juz, index + 1, quarter, onPagePicker) { onSurahIndex(first.surah) }
        sections.forEach { (surah, entries) ->
            if (entries.first().key.ayah == 1) {
                Text(
                    quran.surahs[surah - 1].arabic,
                    Modifier.fillMaxWidth().padding(vertical = 6.dp)
                        .border(1.dp, MushafGold, RoundedCornerShape(6.dp)).padding(vertical = 8.dp),
                    color = MushafGold,
                    textAlign = TextAlign.Center,
                    fontFamily = PageFont,
                    fontSize = 24.sp
                )
            }
            val palette = LocalMushafPalette.current
            val text = remember(entries, selectedAyah, shadedPassages, quarterStarts, palette) {
                buildAnnotatedString {
                    entries.forEachIndexed { position, verse ->
                        if (position > 0) {
                            val previous = entries[position - 1].key
                            if (verse.key in shadedPassages && previous in shadedPassages) {
                                withStyle(SpanStyle(background = palette.passage)) { append(' ') }
                            } else {
                                append(' ')
                            }
                        }
                        val background = when (verse.key) {
                            selectedAyah -> palette.selection
                            in shadedPassages -> palette.passage
                            else -> Color.Unspecified
                        }
                        if (verse.key in quarterStarts) {
                            withStyle(SpanStyle(color = palette.gold)) { append("۞\u00A0") }
                        }
                        withLink(
                            LinkAnnotation.Clickable(
                                tag = verse.key.toString(),
                                styles = TextLinkStyles(style = SpanStyle(background = background)),
                                linkInteractionListener = { selectAyah(verse.key) }
                            )
                        ) {
                            append(verse.text)
                            append('\u00A0')
                            withStyle(SpanStyle(color = palette.gold, fontSize = 19.sp)) {
                                append("﴿${arabicNumber(verse.key.ayah)}﴾")
                            }
                        }
                    }
                }
            }
            Text(
                text,
                Modifier.fillMaxWidth().padding(bottom = 12.dp),
                style = TextStyle(
                    color = MushafInk,
                    fontFamily = PageFont,
                    fontSize = 26.sp * (zoom ?: 1f),
                    lineHeight = 38.sp * (zoom ?: 1f),
                    textAlign = TextAlign.Right,
                    textDirection = TextDirection.Rtl
                )
            )
        }
    }
}

@Composable
private fun PageHeading(
    surah: String,
    juz: Int,
    page: Int,
    quarter: String?,
    onPagePicker: () -> Unit,
    onSurah: () -> Unit
) {
    Row(
        Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("الجزء ${arabicNumber(juz)}", color = MushafGold, fontSize = 16.sp)
            Text(
                arabicNumber(page),
                Modifier.clip(RoundedCornerShape(12.dp))
                    .clickable(onClickLabel = "Go to page") { onPagePicker() }
                    .border(1.dp, MushafGold, RoundedCornerShape(12.dp))
                    .padding(horizontal = 12.dp, vertical = 2.dp)
                    .semantics { contentDescription = "Page $page, go to page" },
                color = MushafGold,
                fontSize = 15.sp
            )
        }
        if (quarter != null) Text("۞ $quarter", color = MushafGold, fontSize = 15.sp)
        Text(
            surah,
            Modifier.clickable(onClickLabel = "Open surah list") { onSurah() }.padding(vertical = 4.dp),
            color = MushafGold,
            fontSize = 16.sp
        )
    }
}

internal fun arabicNumber(number: Int) =
    number.toString().map { '٠' + (it - '0') }.joinToString("")
