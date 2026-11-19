package io.github.mrafik92.quran

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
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
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
        Picker("Translation", Edition.translations, edition, { it.label }) { onOptions(options.copy(translation = it)) }
        Picker("Reciter", Reciter.entries, reciter, { it.label }, onPick = onReciter)
    }
    val uri = LocalUriHandler.current
    TextButton(onClick = { uri.openUri(edition.source) }, modifier = Modifier.padding(horizontal = 8.dp)) {
        Text(edition.attribution, style = MaterialTheme.typography.labelMedium)
    }
    when (translation) {
        Notes.Loading -> LinearProgressIndicator(Modifier.fillMaxWidth())
        Notes.Unavailable -> TextButton(onClick = { retry++ }) { Text("Translation unavailable · Retry") }
        is Notes.Ready -> Unit
    }
    LazyColumn(state = state, contentPadding = PaddingValues(16.dp)) {
        items(verses, key = { it.key.toString() }) { verse ->
            Text("Ayah ${verse.key.ayah}", style = MaterialTheme.typography.labelMedium)
            Text(
                verse.text,
                Modifier.fillMaxWidth().padding(vertical = 8.dp),
                fontSize = 30.sp,
                lineHeight = 55.sp,
                textAlign = TextAlign.Right
            )
            val note = (translation as? Notes.Ready)?.values?.get(verse.key.ayah)
            if (note != null) {
                Text(note.text)
                if (note.footnotes.isNotBlank()) {
                    Text(note.footnotes, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 6.dp))
                }
            }
            FlowRow {
                TextButton(onClick = { onPlay(verse.key) }) { Text("Play") }
                TextButton(onClick = { studyAyah = verse.key }) { Text("Tafseer") }
                TextButton(onClick = { onBookmark(verse.key) }) {
                    Text(if (verse.key.toString() in bookmarks) "Remove bookmark" else "Bookmark")
                }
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
        title = { Text("Tafseer · $key") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Picker("Tafseer edition", Edition.tafseers, options.tafseer, { it.label }) {
                    onOptions(options.copy(tafseer = it))
                }
                StudyNoteContent(surah, key, options.tafseer)
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } }
    )
}

@Composable
internal fun StudyNoteContent(surah: Surah, key: VerseKey, edition: Edition) {
    val uri = LocalUriHandler.current
    var retry by remember { mutableIntStateOf(0) }
    val notes = notesFor(edition, surah, retry)
    val category = if (edition.isTafseer) "Tafseer" else "Translation"
    val noteStyle = LocalTextStyle.current.copy(
        textAlign = if (edition.isTafseer) TextAlign.Right else TextAlign.Start,
        textDirection = if (edition.isTafseer) TextDirection.Rtl else TextDirection.ContentOrLtr
    )
    TextButton(onClick = { uri.openUri(edition.source) }) { Text(edition.attribution) }
    when (notes) {
        Notes.Loading -> CircularProgressIndicator()
        Notes.Unavailable -> TextButton(onClick = { retry++ }) { Text("$category unavailable · Retry") }
        is Notes.Ready -> {
            val note = notes.values.getValue(key.ayah)
            Text(note.text, Modifier.fillMaxWidth(), style = noteStyle)
            if (note.footnotes.isNotBlank()) Text(note.footnotes, Modifier.fillMaxWidth(), style = noteStyle)
        }
    }
}

@Composable
internal fun <T> Picker(
    label: String,
    options: List<T>,
    selected: T,
    name: (T) -> String,
    icon: ImageVector? = null,
    onPick: (T) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        if (icon == null) {
            TextButton(onClick = { expanded = true }) { Text(label) }
        } else {
            AyahAction(icon, label) { expanded = true }
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            options.forEach { option ->
                DropdownMenuItem(
                    text = { Text(if (option == selected) "${name(option)} ✓" else name(option)) },
                    onClick = {
                        onPick(option)
                        expanded = false
                    }
                )
            }
        }
    }
}
