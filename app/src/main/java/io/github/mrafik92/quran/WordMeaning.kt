package io.github.mrafik92.quran

import android.annotation.SuppressLint
import android.graphics.Paint
import android.graphics.Typeface
import android.view.Gravity
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogWindowProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URI
import java.text.Normalizer
import kotlin.math.max
import kotlin.math.min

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

/** A long-pressed word, the page font it is drawn in, and its bounds in the window. */
internal data class PressedWord(val word: MadaniWord, val font: Typeface, val anchor: Rect)

@Composable
internal fun WordMeaningDialog(pressed: PressedWord, surah: Surah, onDismiss: () -> Unit) {
    val word = pressed.word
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
    val placement = cardPlacement(pressed.anchor)
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        AlertDialog(
            onDismissRequest = onDismiss,
            modifier = Modifier.heightIn(max = placement.maxHeight),
            title = {
                MoveDialog(placement.side)
                Text(stringResource(R.string.word_meaning))
            },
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
                    PageWord(word, pressed.font, meaning?.arabic)
                    when {
                        meaning != null -> {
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
                            ExternalLinkButton(
                                stringResource(R.string.quranpedia),
                                "https://api.quranpedia.net/embed?surah=${word.key.surah}&ayah=${word.key.ayah}&type=meanings"
                            )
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

/**
 * The screen edge the word card moves to, so it does not cover the pressed word. Sides follow the word's
 * position in the window, not the reading direction.
 */
@SuppressLint("RtlHardcoded")
internal enum class CardSide(val gravity: Int) {
    Top(Gravity.TOP or Gravity.CENTER_HORIZONTAL),
    Bottom(Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL),
    Left(Gravity.LEFT or Gravity.CENTER_VERTICAL),
    Right(Gravity.RIGHT or Gravity.CENTER_VERTICAL)
}

/**
 * The half of a [width] by [height] screen away from [anchor]: above or below it in portrait, and beside it in
 * landscape, where the card is too tall to fit above or below a line.
 */
internal fun cardSide(anchor: Rect, width: Float, height: Float): CardSide = when {
    width > height -> if (anchor.center.x < width / 2) CardSide.Right else CardSide.Left
    anchor.center.y < height / 2 -> CardSide.Bottom
    else -> CardSide.Top
}

private class CardPlacement(val side: CardSide, val maxHeight: Dp)

/**
 * Puts the card on the side of the screen away from [anchor]. Above or below the word, it is kept short enough to
 * leave the marked word in view where there is room, and long content scrolls inside it.
 */
@Composable
private fun cardPlacement(anchor: Rect): CardPlacement {
    val density = LocalDensity.current
    val root = LocalView.current.rootView
    val screen = root.height.toFloat()
    val bars = WindowInsets.systemBars
    val side = cardSide(anchor, root.width.toFloat(), screen)
    val room = with(density) {
        when (side) {
            CardSide.Bottom -> screen - anchor.bottom - bars.getBottom(this)
            CardSide.Top -> anchor.top - bars.getTop(this)
            CardSide.Left, CardSide.Right -> return CardPlacement(side, Dp.Infinity)
        } - (CardMargin + CardGap).toPx()
    }
    return CardPlacement(side, with(density) { max(room, screen * 0.45f).toDp() })
}

private val CardMargin = 16.dp
private val CardGap = 12.dp

/** Moves the dialog's window to [side]. Call from inside the dialog's content. */
@Composable
private fun MoveDialog(side: CardSide) {
    val window = (LocalView.current.parent as? DialogWindowProvider)?.window ?: return
    val margin = with(LocalDensity.current) { CardMargin.roundToPx() }
    SideEffect {
        window.attributes = window.attributes.apply {
            gravity = side.gravity
            x = if (side == CardSide.Left || side == CardSide.Right) margin else 0
            y = if (side == CardSide.Top || side == CardSide.Bottom) margin else 0
        }
    }
}

/**
 * The word as the page draws it, in the same page font and colors, so it shows before the lookup ends. Screen
 * readers get the Uthmani spelling, [spelling], once it has loaded.
 */
@Composable
private fun PageWord(word: MadaniWord, font: Typeface, spelling: String?) {
    val ink = MushafInk
    Canvas(Modifier.fillMaxWidth().height(64.dp).clearAndSetSemantics { spelling?.let { contentDescription = it } }) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = font
            textSize = 40.sp.toPx()
            color = ink.toArgb()
        }
        val width = paint.measureText(word.glyphs)
        if (width > size.width) paint.textSize *= size.width / width
        val baseline = center.y - (paint.ascent() + paint.descent()) / 2
        // Start at the right edge, where the dialog's right-to-left text starts.
        drawIntoCanvas { it.nativeCanvas.drawText(word.glyphs, size.width - min(width, size.width), baseline, paint) }
    }
}

/** A text button that leaves the app, marked with the open-in-new icon. */
@Composable
private fun ExternalLinkButton(label: String, url: String) {
    val uri = LocalUriHandler.current
    TextButton(onClick = { uri.openUri(url) }) {
        Text(label)
        Spacer(Modifier.width(8.dp))
        Icon(OpenInNew, contentDescription = stringResource(R.string.open_website), Modifier.size(18.dp))
    }
}

@Composable
private fun WordContextTafseer(surah: Surah, key: VerseKey) {
    var retry by remember(key) { mutableIntStateOf(0) }
    val notes = notesFor(Edition.MUYASSAR, surah, retry)
    Text(stringResource(R.string.tafseer_ayah, arabicNumber(key.ayah)), style = MaterialTheme.typography.titleSmall)
    when (notes) {
        Notes.Loading -> CircularProgressIndicator()
        Notes.Unavailable -> TextButton(onClick = { retry++ }) { Text(stringResource(R.string.tafseer_retry)) }
        is Notes.Ready -> {
            val note = notes.values.getValue(key.ayah)
            Text(note.text, style = MaterialTheme.typography.bodyMedium)
            if (note.footnotes.isNotBlank()) Text(note.footnotes, style = MaterialTheme.typography.bodySmall)
            ExternalLinkButton(
                stringResource(R.string.word_tafseer_source),
                "https://quranenc.com/ar/browse/arabic_moyassar/${key.surah}/${key.ayah}"
            )
        }
    }
}
