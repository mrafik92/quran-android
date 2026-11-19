package io.github.mrafik92.quran

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.withContext

internal sealed interface Notes {
    data object Loading : Notes
    data object Unavailable : Notes
    data class Ready(val values: Map<Int, StudyNote>) : Notes
}

@Composable
internal fun notesFor(edition: Edition, surah: Surah, retry: Int): Notes {
    return key(edition, surah, retry) {
        produceState<Notes>(Notes.Loading) {
            value = try {
                Notes.Ready(withContext(Dispatchers.IO) { edition.read(surah) })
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
    reciter: Reciter,
    options: StudyOptions,
    onOptions: (StudyOptions) -> Unit,
    bookmarks: Set<String>,
    onReciter: (Reciter) -> Unit,
    onPosition: (Int) -> Unit,
    onBookmark: (VerseKey) -> Unit,
    onPlay: (VerseKey) -> Unit
) {
    val edition = options.translation
    val state = rememberLazyListState(initialFirstVisibleItemIndex = startAyah - 1)
    var studyAyah by remember { mutableStateOf<VerseKey?>(null) }
    var retry by remember { mutableIntStateOf(0) }
    val translation = notesFor(edition, surah, retry)
    LaunchedEffect(state) {
        snapshotFlow { state.firstVisibleItemIndex }.collect { onPosition(it + 1) }
    }
    // The chips name the current translation and reciter, like the ayah sheet's pickers.
    FlowRow(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        itemVerticalAlignment = Alignment.CenterVertically
    ) {
        ChoiceChip(
            stringResource(R.string.translation), Edition.translations, edition, { stringResource(it.label) },
            icon = PlayerIcons.Translate
        ) { onOptions(options.copy(translation = it)) }
        ChoiceChip(
            stringResource(R.string.reciter), Reciter.entries, reciter, { stringResource(it.label) },
            icon = PlayerIcons.Headphones, label = stringResource(reciter.shortLabel), onPick = onReciter
        )
    }
    EditionSource(edition, Modifier.padding(horizontal = 8.dp))
    when (translation) {
        Notes.Loading -> LinearProgressIndicator(Modifier.fillMaxWidth())
        Notes.Unavailable -> LoadErrorRow(
            stringResource(R.string.translation_load_error), onRetry = { retry++ }, Modifier.padding(horizontal = 16.dp)
        )
        is Notes.Ready -> Unit
    }
    LazyColumn(state = state, contentPadding = PaddingValues(16.dp)) {
        items(verses, key = { it.key.toString() }) { verse ->
            Text(stringResource(R.string.ayah_number, arabicNumber(verse.key.ayah)), style = MaterialTheme.typography.labelMedium)
            StudyAyahCalligraphy(verse, page(verse.key), tajweed, Modifier.padding(vertical = 8.dp), fontSize = 28.sp)
            val note = (translation as? Notes.Ready)?.values?.get(verse.key.ayah)
            if (note != null) StudyNoteParagraphs(note, edition)
            // The ayah sheet's captioned icons, for the actions that apply to one ayah here.
            val bookmarked = verse.key.toString() in bookmarks
            Row(Modifier.padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                SheetAction(PlayerIcons.Play, stringResource(R.string.action_play), stringResource(R.string.play)) {
                    onPlay(verse.key)
                }
                SheetAction(
                    PlayerIcons.Study, stringResource(R.string.display_tafseer),
                    stringResource(R.string.tafseer_ayah, arabicNumber(verse.key.ayah))
                ) { studyAyah = verse.key }
                SheetAction(
                    if (bookmarked) PlayerIcons.Bookmark else PlayerIcons.BookmarkOutline,
                    stringResource(if (bookmarked) R.string.action_bookmarked else R.string.action_bookmark),
                    stringResource(if (bookmarked) R.string.remove_bookmark else R.string.add_bookmark)
                ) { onBookmark(verse.key) }
            }
            HorizontalDivider(Modifier.padding(bottom = 12.dp))
        }
    }
    studyAyah?.let { key -> TafseerDialog(surah, key, options, onOptions) { studyAyah = null } }
}

@Composable
private fun TafseerDialog(
    surah: Surah, key: VerseKey, options: StudyOptions, onOptions: (StudyOptions) -> Unit, onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.tafseer_ayah, arabicNumber(key.ayah))) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                ChoiceChip(stringResource(R.string.tafseer_edition), Edition.tafseers, options.tafseer, { stringResource(it.label) }) {
                    onOptions(options.copy(tafseer = it))
                }
                StudyNoteContent(surah, key, options.tafseer)
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.done)) } }
    )
}

@Composable
internal fun StudyNoteContent(surah: Surah, key: VerseKey, edition: Edition) {
    var retry by remember { mutableIntStateOf(0) }
    val notes = notesFor(edition, surah, retry)
    when (notes) {
        Notes.Loading -> CircularProgressIndicator()
        Notes.Unavailable -> LoadErrorRow(
            stringResource(if (edition.isTafseer) R.string.tafseer_load_error else R.string.translation_load_error),
            onRetry = { retry++ }
        )
        is Notes.Ready -> StudyNoteParagraphs(notes.values.getValue(key.ayah), edition)
    }
    EditionCaption(edition)
}

@Composable
private fun editionAttribution(edition: Edition): String {
    val englishCredit = edition.englishCredit
    return if (englishCredit == null) {
        stringResource(
            R.string.tafseer_attribution, stringResource(edition.label),
            arabicDigits(edition.version.replace('.', '٫'))
        )
    } else {
        stringResource(R.string.translation_attribution, stringResource(englishCredit), edition.version)
    }
}

@Composable
internal fun EditionSource(edition: Edition, modifier: Modifier = Modifier) {
    val uri = LocalUriHandler.current
    val direction = if (edition.isTafseer) LayoutDirection.Rtl else LayoutDirection.Ltr
    val attribution = editionAttribution(edition)
    CompositionLocalProvider(LocalLayoutDirection provides direction) {
        Box(modifier.fillMaxWidth(), contentAlignment = Alignment.CenterStart) {
            TextButton(onClick = { uri.openUri(edition.source) }) {
                Text(attribution, style = MaterialTheme.typography.labelMedium)
            }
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

@Composable
private fun StudyNoteParagraphs(note: StudyNote, edition: Edition) {
    val layoutDirection = if (edition.isTafseer) LayoutDirection.Rtl else LayoutDirection.Ltr
    val textDirection = if (edition.isTafseer) TextDirection.Rtl else TextDirection.Ltr
    CompositionLocalProvider(LocalLayoutDirection provides layoutDirection) {
        Text(note.text, Modifier.fillMaxWidth(), style = LocalTextStyle.current.copy(textDirection = textDirection))
        if (note.footnotes.isNotBlank()) {
            Text(
                note.footnotes, Modifier.fillMaxWidth().padding(top = 6.dp),
                style = MaterialTheme.typography.bodySmall.copy(textDirection = textDirection)
            )
        }
    }
}
