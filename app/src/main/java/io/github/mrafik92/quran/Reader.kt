package io.github.mrafik92.quran

import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal sealed interface Notes {
    data object Loading : Notes
    data object Unavailable : Notes
    data class Ready(val values: Map<Int, StudyNote>) : Notes
}

/**
 * Recently read surahs' notes. The study view, the ayah sheet and the dialogs read the same surah, and a long
 * tafseer such as Ibn Kathir runs to megabytes for a long surah, so it is not read again for each of them. Behind
 * it, [OfflineStore] reads a downloaded or earlier-saved surah from the device, and saves one read online.
 */
private object NotesCache {
    private val values = object : LinkedHashMap<Pair<Edition, Int>, Map<Int, StudyNote>>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Pair<Edition, Int>, Map<Int, StudyNote>>) =
            size > 6
    }

    fun read(store: OfflineStore, edition: Edition, surah: Surah): Map<Int, StudyNote> {
        val key = edition to surah.number
        synchronized(values) { values[key] }?.let { return it }
        return store.readNotes(edition.key, surah.number, edition.provider.refreshAfter) { edition.read(surah) }
            .also { synchronized(values) { values[key] = it } }
    }
}

@Composable
internal fun notesFor(edition: Edition, surah: Surah, retry: Int): Notes {
    val context = LocalContext.current
    return key(edition, surah, retry) {
        produceState<Notes>(Notes.Loading) {
            value = try {
                Notes.Ready(withContext(Dispatchers.IO) { NotesCache.read(Offline.store(context), edition, surah) })
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                Notes.Unavailable
            }
        }.value
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun Reader(
    surah: Surah,
    verses: List<Verse>,
    startAyah: Int,
    page: (VerseKey) -> Int,
    tajweed: Boolean,
    options: StudyOptions,
    onOptions: (StudyOptions) -> Unit,
    bookmarks: Set<String>,
    onPosition: (Int) -> Unit,
    onBookmark: (VerseKey) -> Unit,
    onPlay: (VerseKey) -> Unit
) {
    val edition = options.beneath
    val state = rememberLazyListState(initialFirstVisibleItemIndex = startAyah - 1)
    val scope = rememberCoroutineScope()
    var dialogAyah by remember { mutableStateOf<VerseKey?>(null) }
    var retry by remember { mutableIntStateOf(0) }
    val notes = notesFor(edition, surah, retry)
    val shared = remember(notes) { (notes as? Notes.Ready)?.values?.let(::sharedNoteRanges).orEmpty() }
    // The ayat whose long note the reader has unfolded, for this edition.
    val unfolded = rememberSaveable(edition, saver = listSaver({ it.toList() }, { it.toMutableStateList() })) {
        mutableStateListOf<Int>()
    }
    LaunchedEffect(state) {
        snapshotFlow { state.firstVisibleItemIndex }.collect { onPosition(it + 1) }
    }
    // One line: the chip picks what is set under each ayah and its credit sits beside it.
    FlowRow(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        itemVerticalAlignment = Alignment.CenterVertically
    ) {
        ChoiceChip(
            stringResource(R.string.study_beneath), Edition.tafseers + Edition.translations, edition,
            { stringResource(it.label) },
            icon = if (edition.isTafseer) PlayerIcons.Study else PlayerIcons.Translate,
            section = { stringResource(if (it.isTafseer) R.string.source_group_tafseer else R.string.source_group_translations) }
        ) { onOptions(options.beneath(it)) }
        EditionSource(edition)
    }
    when (notes) {
        Notes.Loading -> LinearProgressIndicator(Modifier.fillMaxWidth())
        Notes.Unavailable -> LoadErrorRow(
            stringResource(if (edition.isTafseer) R.string.tafseer_load_error else R.string.translation_load_error),
            onRetry = { retry++ }, Modifier.padding(horizontal = 16.dp)
        )
        is Notes.Ready -> Unit
    }
    // Each ayah's action opens the kind of note that is not already under it.
    val other = if (edition.isTafseer) options.translation else options.tafseer
    // Two fingers resize the text. The gesture is taken before the list sees it, so one finger still scrolls.
    val currentOptions by rememberUpdatedState(options)
    val setOptions by rememberUpdatedState(onOptions)
    val pinch = Modifier.pointerInput(Unit) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            do {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                if (event.changes.count { it.pressed } >= 2) {
                    val change = event.calculateZoom()
                    if (change != 1f) setOptions(currentOptions.zoomed(change))
                    event.changes.forEach { it.consume() }
                }
            } while (event.changes.any { it.pressed })
        }
    }
    LazyColumn(Modifier.then(pinch), state = state, contentPadding = PaddingValues(16.dp)) {
        items(verses, key = { it.key.toString() }) { verse ->
            // The ayah's number and its three actions share one line, so each ayah is its text and little else.
            val ayah = verse.key.ayah
            val bookmarked = verse.key.toString() in bookmarks
            val quiet = MaterialTheme.colorScheme.onSurfaceVariant
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.ayah_number, arabicNumber(ayah)),
                    Modifier.weight(1f), color = quiet, style = MaterialTheme.typography.labelLarge
                )
                IconButton(onClick = { onPlay(verse.key) }) {
                    Icon(PlayerIcons.Play, contentDescription = stringResource(R.string.play), tint = quiet)
                }
                IconButton(onClick = { dialogAyah = verse.key }) {
                    Icon(
                        if (other.isTafseer) PlayerIcons.Study else PlayerIcons.Translate, tint = quiet,
                        contentDescription = stringResource(
                            if (other.isTafseer) R.string.tafseer_ayah else R.string.translation_ayah, arabicNumber(ayah)
                        )
                    )
                }
                IconButton(onClick = { onBookmark(verse.key) }) {
                    Icon(
                        if (bookmarked) PlayerIcons.Bookmark else PlayerIcons.BookmarkOutline,
                        contentDescription = stringResource(if (bookmarked) R.string.remove_bookmark else R.string.add_bookmark),
                        tint = if (bookmarked) MaterialTheme.colorScheme.primary else quiet
                    )
                }
            }
            ScaledText(options.textScale) { Column {
            StudyAyahCalligraphy(verse, page(verse.key), tajweed, Modifier.padding(bottom = 8.dp), fontSize = 28.sp)
            val note = (notes as? Notes.Ready)?.values?.get(ayah)
            val range = shared[ayah]
            if (note != null && range != null && range.first != ayah) {
                SharedNoteReference(edition, range.first) {
                    scope.launch { state.animateScrollToItem(range.first - 1) }
                }
            } else if (note != null) {
                range?.let { SharedNoteRange(edition, it) }
                FoldableNote(note, edition, folded = ayah !in unfolded) { fold ->
                    if (fold) {
                        unfolded -= ayah
                        // Folding a note read far down would leave the reader below its ayah, so bring it back.
                        val top = state.layoutInfo.visibleItemsInfo.firstOrNull { it.key == verse.key.toString() }?.offset
                        if (top != null && top < 0) scope.launch { state.animateScrollToItem(ayah - 1) }
                    } else {
                        unfolded += ayah
                    }
                }
            } else if (notes is Notes.Ready) {
                MissingNote()
            }
            } }
            HorizontalDivider(Modifier.padding(top = 16.dp, bottom = 4.dp), color = MaterialTheme.colorScheme.outlineVariant)
        }
    }
    dialogAyah?.let { key -> StudyNoteDialog(surah, key, other, options, onOptions) { dialogAyah = null } }
}

/**
 * Maps each ayah whose note covers more than one ayah to that range. QuranEnc repeats a commentary written for
 * several ayat on each of them, word for word. Identical notes further apart, such as for the refrain in Ar-Rahman,
 * explain repeated ayat one at a time, so only consecutive ayat are joined.
 */
internal fun sharedNoteRanges(notes: Map<Int, StudyNote>): Map<Int, IntRange> {
    val ranges = mutableMapOf<Int, IntRange>()
    val last = notes.keys.maxOrNull() ?: return ranges
    var first = 0
    for (ayah in 1..last + 1) {
        val note = notes[ayah]
        if (ayah > 1 && note != null && note.text.isNotBlank() && note == notes[ayah - 1]) continue
        if (first != 0 && ayah - 1 > first) (first..<ayah).forEach { ranges[it] = first..<ayah }
        first = ayah
    }
    return ranges
}

/** Says that the edition has no note of its own for an ayah, rather than leaving the space empty. */
@Composable
private fun MissingNote() {
    Text(
        stringResource(R.string.no_ayah_note),
        Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.bodyMedium
    )
}

/** Names the ayat a shared note covers, above the note on the first of them. */
@Composable
private fun SharedNoteRange(edition: Edition, range: IntRange) {
    Text(
        stringResource(
            if (edition.isTafseer) R.string.tafseer_shared_range else R.string.translation_shared_range,
            ayahRangeLabel(range.first, range.last)
        ),
        Modifier.fillMaxWidth().padding(bottom = 4.dp),
        color = MaterialTheme.colorScheme.primary,
        style = MaterialTheme.typography.labelLarge
    )
}

/** Stands in for a note given with an earlier ayah, and scrolls back to it when tapped. */
@Composable
private fun SharedNoteReference(edition: Edition, first: Int, onClick: () -> Unit) {
    Surface(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium)
            .clickable(onClickLabel = stringResource(R.string.go_to_ayah, arabicNumber(first)), onClick = onClick),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerHigh
    ) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(PlayerIcons.ArrowUpward, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Text(
                stringResource(
                    if (edition.isTafseer) R.string.tafseer_shared_above else R.string.translation_shared_above,
                    arabicNumber(first)
                ),
                Modifier.padding(start = 8.dp),
                style = MaterialTheme.typography.bodyMedium
            )
        }
    }
}

@Composable
private fun StudyNoteDialog(
    surah: Surah,
    key: VerseKey,
    edition: Edition,
    options: StudyOptions,
    onOptions: (StudyOptions) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(stringResource(if (edition.isTafseer) R.string.tafseer_ayah else R.string.translation_ayah, arabicNumber(key.ayah)))
        },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (edition.isTafseer) {
                    ChoiceChip(stringResource(R.string.tafseer_edition), Edition.tafseers, edition, { stringResource(it.label) }) {
                        onOptions(options.copy(tafseer = it))
                    }
                } else {
                    ChoiceChip(stringResource(R.string.translation_edition), Edition.translations, edition, { stringResource(it.label) }) {
                        onOptions(options.copy(translation = it))
                    }
                }
                StudyNoteContent(surah, key, edition, options.textScale)
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.done)) } }
    )
}

@Composable
internal fun StudyNoteContent(surah: Surah, key: VerseKey, edition: Edition, textScale: Float = 1f) {
    var retry by remember { mutableIntStateOf(0) }
    val notes = notesFor(edition, surah, retry)
    when (notes) {
        Notes.Loading -> CircularProgressIndicator()
        Notes.Unavailable -> LoadErrorRow(
            stringResource(if (edition.isTafseer) R.string.tafseer_load_error else R.string.translation_load_error),
            onRetry = { retry++ }
        )
        is Notes.Ready -> {
            val range = remember(notes) { sharedNoteRanges(notes.values) }[key.ayah]
            val note = notes.values[key.ayah]
            ScaledText(textScale) { Column {
                if (note == null) {
                    MissingNote()
                } else {
                    range?.let { SharedNoteRange(edition, it) }
                    StudyNoteParagraphs(note, edition)
                }
            } }
        }
    }
    EditionCaption(edition)
}

/** The credit shown under a translation or tafseer and in the sources list. */
@Composable
internal fun editionAttribution(edition: Edition): String {
    val englishCredit = edition.englishCredit
    return when {
        englishCredit != null ->
            stringResource(R.string.translation_attribution, stringResource(englishCredit), edition.version)
        edition.provider == EditionProvider.QuranCom ->
            stringResource(R.string.tafseer_quran_com_attribution, stringResource(edition.label))
        else -> stringResource(
            R.string.tafseer_attribution, stringResource(edition.label),
            arabicDigits(edition.version.replace('.', '٫'))
        )
    }
}

@Composable
internal fun EditionSource(edition: Edition, modifier: Modifier = Modifier) {
    val uri = LocalUriHandler.current
    val direction = if (edition.isTafseer) LayoutDirection.Rtl else LayoutDirection.Ltr
    val attribution = editionAttribution(edition)
    CompositionLocalProvider(LocalLayoutDirection provides direction) {
        TextButton(
            onClick = { uri.openUri(edition.source) },
            modifier = modifier,
            colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurfaceVariant)
        ) {
            Text(attribution, style = MaterialTheme.typography.labelMedium)
        }
    }
}

/** The edition's attribution as a small caption link, set under its text in the text's direction. */
@Composable
private fun EditionCaption(edition: Edition) {
    val attribution = editionAttribution(edition)
    val link = LinkAnnotation.Url(
        edition.source,
        TextLinkStyles(SpanStyle(color = MaterialTheme.colorScheme.primary, textDecoration = TextDecoration.Underline))
    )
    val direction = if (edition.isTafseer) LayoutDirection.Rtl else LayoutDirection.Ltr
    CompositionLocalProvider(LocalLayoutDirection provides direction) {
        Text(
            buildAnnotatedString { withLink(link) { append(attribution) } },
            Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 4.dp),
            style = MaterialTheme.typography.bodySmall.copy(
                textDirection = if (edition.isTafseer) TextDirection.Rtl else TextDirection.Ltr
            )
        )
    }
}

/** Lines of a note shown under its ayah before it folds, and of its footnotes. */
private const val FoldedNoteLines = 6
private const val FoldedFootnoteLines = 2

/**
 * A note under an ayah in the study view. A long one shows its first lines and a control that opens the rest, so
 * a long tafseer such as Ibn Kathir doesn't push the next ayah several screens away. Short notes show in full.
 */
@Composable
private fun FoldableNote(note: StudyNote, edition: Edition, folded: Boolean, onFold: (Boolean) -> Unit) {
    // Learned from the folded layout, so an unfolded note keeps its control to fold again.
    var long by remember(note) { mutableStateOf(false) }
    StudyNoteParagraphs(note, edition, folded = folded) { if (it) long = true }
    if (long) {
        TextButton(onClick = { onFold(!folded) }, contentPadding = PaddingValues(horizontal = 4.dp)) {
            Text(stringResource(if (folded) R.string.note_show_more else R.string.note_show_less))
            Icon(
                if (folded) PlayerIcons.ExpandMore else PlayerIcons.ExpandLess, contentDescription = null,
                Modifier.padding(start = 4.dp).size(18.dp)
            )
        }
    }
}

@Composable
private fun StudyNoteParagraphs(
    note: StudyNote,
    edition: Edition,
    folded: Boolean = false,
    onOverflow: (Boolean) -> Unit = {}
) {
    val layoutDirection = if (edition.isTafseer) LayoutDirection.Rtl else LayoutDirection.Ltr
    val textDirection = if (edition.isTafseer) TextDirection.Rtl else TextDirection.Ltr
    CompositionLocalProvider(LocalLayoutDirection provides layoutDirection) {
        Text(
            note.text, Modifier.fillMaxWidth(),
            maxLines = if (folded) FoldedNoteLines else Int.MAX_VALUE,
            overflow = TextOverflow.Ellipsis,
            onTextLayout = { if (folded) onOverflow(it.hasVisualOverflow) },
            style = LocalTextStyle.current.copy(textDirection = textDirection)
        )
        if (note.footnotes.isNotBlank()) {
            Text(
                note.footnotes, Modifier.fillMaxWidth().padding(top = 6.dp),
                maxLines = if (folded) FoldedFootnoteLines else Int.MAX_VALUE,
                overflow = TextOverflow.Ellipsis,
                onTextLayout = { if (folded) onOverflow(it.hasVisualOverflow) },
                style = MaterialTheme.typography.bodySmall.copy(textDirection = textDirection)
            )
        }
    }
}
