package io.github.mrafik92.quran

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URI
import java.text.Normalizer

private data class ArabicGloss(val text: String, val book: String, val phrase: String?)
private data class WordMeaning(val arabic: String, val gloss: ArabicGloss?)

private fun fetchWordData(url: String): String {
    val connection = URI(url).toURL().openConnection() as HttpURLConnection
    connection.connectTimeout = 8_000
    connection.readTimeout = 8_000
    return try {
        connection.inputStream.bufferedReader().use { it.readText() }
    } finally {
        connection.disconnect()
    }
}

private val ArabicReadingMarks = Regex("[\\p{M}ـۥۦ]")

private fun String.wordSpelling() = Normalizer.normalize(this, Normalizer.Form.NFC)
    .replace(ArabicReadingMarks, "")
    .replace('ٱ', 'ا')
    .trim()

private val WordSeparators = Regex("[\\s\\p{Z}]+")

/** Returns how many words an entry explains if it uniquely covers the selected occurrence. */
internal fun glossaryMatchLength(verseWords: List<String>, selected: Int, entry: String): Int? {
    val phrase = entry.split(WordSeparators).map { it.wordSpelling() }.filter { it.isNotEmpty() }
    if (phrase.isEmpty()) return null
    val starts = (0..verseWords.size - phrase.size).filter { start ->
        phrase.indices.all { offset -> verseWords[start + offset].wordSpelling() == phrase[offset] }
    }
    val start = starts.singleOrNull() ?: return null
    return phrase.size.takeIf { selected in start until start + phrase.size }
}

private fun loadWordMeaning(word: MadaniWord): WordMeaning {
    val response = fetchWordData(
        "https://api.quran.com/api/v4/verses/by_key/${word.key}?words=true&word_fields=text_uthmani,code_v2"
    )
    val verse = JSONObject(response).getJSONObject("verse")
    check(verse.getString("verse_key") == word.key.toString())
    val entries = verse.getJSONArray("words")
    val words = List(entries.length(), entries::getJSONObject).filter { it.getString("char_type_name") == "word" }
    val selected = words.indexOfFirst { it.getInt("position") == word.position }
    val entry = words[selected]
    // The provider can separate a pause glyph from its word with a space.
    check(entry.getString("code_v2").filterNot(Char::isWhitespace) == word.glyphs.filterNot(Char::isWhitespace))
    val spellings = words.map { it.getString("text_uthmani") }
    val books = JSONArray(fetchWordData(
        "https://api.quranpedia.net/v1/ayah/${word.key.surah}/${word.key.ayah}/meanings"
    ))
    val candidates = buildList {
        for (index in 0 until books.length()) {
            val book = books.getJSONObject(index)
            val name = book.getJSONObject("book_info").getString("name")
            val definitions = book.getJSONArray("words")
            for (definitionIndex in 0 until definitions.length()) {
                val definition = definitions.getJSONObject(definitionIndex)
                val text = definition.getString("text")
                val length = glossaryMatchLength(spellings, selected, text) ?: continue
                val meaning = definition.optString("meaning")
                if (meaning.isNotBlank() && meaning != "null") {
                    add(length to ArabicGloss(meaning, name, text.takeIf { length > 1 }))
                }
            }
        }
    }
    return WordMeaning(spellings[selected], candidates.minByOrNull { it.first }?.second)
}

@Composable
internal fun WordMeaningDialog(word: MadaniWord, surah: Surah, onDismiss: () -> Unit) {
    var retry by remember(word) { mutableIntStateOf(0) }
    var showTafseer by remember(word) { mutableStateOf(false) }
    val result by produceState<Result<WordMeaning>?>(null, word, retry) {
        value = null
        value = try {
            Result.success(withContext(Dispatchers.IO) { loadWordMeaning(word) })
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            Result.failure(failure)
        }
    }
    val uri = LocalUriHandler.current
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text(stringResource(R.string.word_meaning)) },
            text = {
                Column(
                    Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        stringResource(R.string.word_reference, surah.arabic, arabicNumber(word.key.ayah), arabicNumber(word.position)),
                        style = MaterialTheme.typography.labelMedium
                    )
                    val meaning = result?.getOrNull()
                    when {
                        meaning != null -> {
                            Text(meaning.arabic, fontFamily = FontFamily(Font(R.font.amiri_quran)), fontSize = 26.sp)
                            val gloss = meaning.gloss
                            if (gloss == null) {
                                Text(stringResource(R.string.word_no_gloss))
                                if (showTafseer) {
                                    WordContextTafseer(surah, word.key)
                                } else {
                                    TextButton(onClick = { showTafseer = true }) { Text(stringResource(R.string.word_show_tafseer)) }
                                }
                            } else {
                                gloss.phrase?.let { Text(stringResource(R.string.word_phrase, it), style = MaterialTheme.typography.titleSmall) }
                                Text(gloss.text, style = MaterialTheme.typography.bodyLarge)
                                Text(gloss.book, style = MaterialTheme.typography.bodySmall)
                            }
                            TextButton(onClick = {
                                uri.openUri("https://api.quranpedia.net/embed?surah=${word.key.surah}&ayah=${word.key.ayah}&type=meanings")
                            }) { Text(stringResource(R.string.quranpedia)) }
                        }
                        result == null -> CircularProgressIndicator()
                        else -> {
                            Text(stringResource(R.string.word_load_error))
                            TextButton(onClick = { retry++ }) { Text(stringResource(R.string.retry)) }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.done)) } }
        )
    }
}

@Composable
private fun WordContextTafseer(surah: Surah, key: VerseKey) {
    var retry by remember(key) { mutableIntStateOf(0) }
    val notes = notesFor(Edition.MUYASSAR, surah, retry)
    val uri = LocalUriHandler.current
    Text(stringResource(R.string.tafseer_ayah, arabicNumber(key.ayah)), style = MaterialTheme.typography.titleSmall)
    when (notes) {
        Notes.Loading -> CircularProgressIndicator()
        Notes.Unavailable -> TextButton(onClick = { retry++ }) { Text(stringResource(R.string.tafseer_retry)) }
        is Notes.Ready -> {
            val note = notes.values.getValue(key.ayah)
            Text(note.text, style = MaterialTheme.typography.bodyMedium)
            if (note.footnotes.isNotBlank()) Text(note.footnotes, style = MaterialTheme.typography.bodySmall)
            TextButton(onClick = { uri.openUri("https://quranenc.com/ar/browse/arabic_moyassar/${key.surah}/${key.ayah}") }) {
                Text(stringResource(R.string.word_tafseer_source))
            }
        }
    }
}
