package io.github.mrafik92.quran

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

private val ResultFont = FontFamily(Font(R.font.amiri_quran))

/** Search box with surah and ayah results. Tapping a result opens the reader on it. */
@Composable
internal fun SearchScreen(
    quran: Quran,
    search: QuranSearch?,
    query: String,
    onQuery: (String) -> Unit,
    onOpen: (VerseKey) -> Unit
) {
    var results by remember { mutableStateOf<QuranSearch.Results?>(null) }
    // Wait for a short pause in typing, then search off the main thread.
    LaunchedEffect(search, query) {
        val index = search ?: return@LaunchedEffect
        delay(150)
        results = withContext(Dispatchers.Default) { index.search(query) }
    }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    Column(Modifier.fillMaxSize()) {
        OutlinedTextField(
            value = query,
            onValueChange = onQuery,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).focusRequester(focus),
            singleLine = true,
            shape = RoundedCornerShape(28.dp),
            placeholder = { Text("Surah name or words · اسم السورة أو كلمات") },
            leadingIcon = { Icon(PlayerIcons.Search, contentDescription = null) },
            trailingIcon = {
                if (query.isNotEmpty()) {
                    IconButton(onClick = { onQuery("") }) { Icon(PlayerIcons.Close, contentDescription = "Clear search") }
                }
            },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search)
        )
        val found = results
        LazyColumn(Modifier.fillMaxSize()) {
            when {
                search == null -> item { Note("Preparing search…") }
                query.isBlank() -> item { Note("Type a surah name or number, or Arabic words from an ayah.") }
                found == null -> Unit
                found.surahs.isEmpty() && found.ayat.isEmpty() -> item { Note("No matches.") }
            }
            if (query.isNotBlank() && found != null) {
                if (found.surahs.isNotEmpty()) item { Heading("Surahs · السور") }
                items(found.surahs, key = { "surah-${it.number}" }) { surah ->
                    Row(
                        Modifier.fillMaxWidth().clickable { onOpen(VerseKey(surah.number, 1)) }
                            .padding(horizontal = 24.dp, vertical = 14.dp)
                    ) {
                        Text("${surah.number}. ${surah.name}", Modifier.weight(1f), fontSize = 16.sp)
                        Text(surah.arabic, fontSize = 16.sp)
                    }
                    HorizontalDivider()
                }
                if (found.ayat.isNotEmpty()) {
                    item {
                        Heading(
                            if (found.totalAyat > found.ayat.size) "Ayat · showing ${found.ayat.size} of ${found.totalAyat}"
                            else "Ayat · ${found.totalAyat}"
                        )
                    }
                }
                items(found.ayat, key = { "ayah-${it.key}" }) { verse ->
                    Column(
                        Modifier.fillMaxWidth().clickable { onOpen(verse.key) }
                            .padding(horizontal = 24.dp, vertical = 10.dp)
                    ) {
                        Text(
                            "${quran.surahs[verse.key.surah - 1].arabic} · ${arabicNumber(verse.key.ayah)}",
                            Modifier.fillMaxWidth(),
                            color = MushafGold,
                            fontSize = 13.sp,
                            textAlign = TextAlign.Right
                        )
                        Text(
                            verse.text,
                            Modifier.fillMaxWidth(),
                            fontFamily = ResultFont,
                            fontSize = 20.sp,
                            lineHeight = 34.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Right
                        )
                    }
                    HorizontalDivider()
                }
            }
        }
    }
}

@Composable
private fun Heading(text: String) {
    Text(
        text,
        Modifier.padding(start = 24.dp, end = 24.dp, top = 16.dp, bottom = 6.dp),
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary
    )
}

@Composable
private fun Note(text: String) {
    Text(text, Modifier.padding(24.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
}
