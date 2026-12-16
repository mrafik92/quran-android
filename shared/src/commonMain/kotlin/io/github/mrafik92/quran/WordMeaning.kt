package io.github.mrafik92.quran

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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.LocalWindowInfo
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext
import kotlin.math.max
import kotlin.math.min

/** A long-pressed word, the page font it is drawn in, and its bounds in the window. */
data class PressedWord(val word: MadaniWord, val font: PageFont, val anchor: Rect)

@Composable
fun WordMeaningDialog(pressed: PressedWord, surah: Surah, onDismiss: () -> Unit) {
    val word = pressed.word
    var retry by remember(word) { mutableIntStateOf(0) }
    var showTafseer by remember(word) { mutableStateOf(false) }
    val result by produceState<Result<WordMeaning>?>(null, word, retry) {
        value = null
        value = try {
            // Parsing the glossaries and matching their phrases stays off the main thread.
            Result.success(withContext(IoDispatcher) { loadWordMeaning(word) })
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            Result.failure(failure)
        }
    }
    val placement = cardPlacement(pressed.anchor)
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        DismissOnBack(onDismiss = onDismiss)
        AlertDialog(
            onDismissRequest = onDismiss,
            // Placed first, so it sees the whole screen the dialog is centred in, not the shortened card.
            modifier = Modifier.dialogAt(placement.side, CardMargin).heightIn(max = placement.maxHeight),
            title = { Text(stringResource(Res.string.word_meaning)) },
            text = {
                Column(
                    Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        stringResource(Res.string.word_reference, surah.arabic, arabicNumber(word.key.ayah), arabicNumber(word.position)),
                        style = MaterialTheme.typography.labelMedium
                    )
                    val meaning = result?.getOrNull()
                    PageWord(word, pressed.font, meaning?.arabic)
                    when {
                        meaning != null -> {
                            val gloss = meaning.gloss
                            if (gloss == null) {
                                Text(stringResource(Res.string.word_no_gloss))
                                if (showTafseer) {
                                    WordContextTafseer(surah, word.key)
                                } else {
                                    TextButton(onClick = { showTafseer = true }) { Text(stringResource(Res.string.word_show_tafseer)) }
                                }
                            } else {
                                gloss.phrase?.let { Text(stringResource(Res.string.word_phrase, it), style = MaterialTheme.typography.titleSmall) }
                                Text(gloss.text, style = MaterialTheme.typography.bodyLarge)
                                Text(gloss.book, style = MaterialTheme.typography.bodySmall)
                            }
                            ExternalLinkButton(
                                stringResource(Res.string.quranpedia),
                                "https://api.quranpedia.net/embed?surah=${word.key.surah}&ayah=${word.key.ayah}&type=meanings"
                            )
                        }
                        result == null -> CircularProgressIndicator()
                        else -> LoadErrorRow(stringResource(Res.string.word_load_error), onRetry = { retry++ })
                    }
                }
            },
            confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.done)) } }
        )
    }
}

/**
 * The screen edge the word card moves to, so it does not cover the pressed word. Sides follow the word's
 * position in the window, not the reading direction.
 */
enum class CardSide { Top, Bottom, Left, Right }

/**
 * The half of a [width] by [height] screen away from [anchor]: above or below it in portrait, and beside it in
 * landscape, where the card is too tall to fit above or below a line.
 */
fun cardSide(anchor: Rect, width: Float, height: Float): CardSide = when {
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
    val window = LocalWindowInfo.current.containerSize
    val screen = window.height.toFloat()
    val bars = WindowInsets.systemBars
    val side = cardSide(anchor, window.width.toFloat(), screen)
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

/**
 * Moves the dialog this modifies from the centre of the screen to [side], [margin] from that edge, and centred
 * along it. Apply it to the dialog's content, ahead of anything that limits the content's size.
 */
expect fun Modifier.dialogAt(side: CardSide, margin: Dp): Modifier

/**
 * The word as the page draws it, in the same page font and colors, so it shows before the lookup ends. Screen
 * readers get the Uthmani spelling, [spelling], once it has loaded.
 */
@Composable
private fun PageWord(word: MadaniWord, font: PageFont, spelling: String?) {
    val ink = MushafInk
    val glyphs = rememberGlyphText(font)
    Canvas(Modifier.fillMaxWidth().height(64.dp).clearAndSetSemantics { spelling?.let { contentDescription = it } }) {
        var textSize = 40.sp.toPx()
        val width = glyphs.width(word.glyphs, textSize)
        if (width > size.width) textSize *= size.width / width
        val baseline = font.centeredBaseline(textSize, center.y)
        // Start at the right edge, where the dialog's right-to-left text starts.
        glyphs.draw(this, word.glyphs, textSize, size.width - min(width, size.width), baseline, ink)
    }
}

/** A text button that leaves the app, marked with the open-in-new icon. */
@Composable
private fun ExternalLinkButton(label: String, url: String) {
    val uri = LocalUriHandler.current
    TextButton(onClick = { uri.openUri(url) }) {
        Text(label)
        Spacer(Modifier.width(8.dp))
        Icon(OpenInNew, contentDescription = stringResource(Res.string.open_website), Modifier.size(18.dp))
    }
}

@Composable
private fun WordContextTafseer(surah: Surah, key: VerseKey) {
    var retry by remember(key) { mutableIntStateOf(0) }
    val notes = notesFor(Edition.MUYASSAR, surah, retry)
    Text(stringResource(Res.string.tafseer_ayah, arabicNumber(key.ayah)), style = MaterialTheme.typography.titleSmall)
    when (notes) {
        Notes.Loading -> CircularProgressIndicator()
        Notes.Unavailable -> LoadErrorRow(stringResource(Res.string.tafseer_load_error), onRetry = { retry++ })
        is Notes.Ready -> {
            val note = notes.values.getValue(key.ayah)
            Text(note.text, style = MaterialTheme.typography.bodyMedium)
            if (note.footnotes.isNotBlank()) Text(note.footnotes, style = MaterialTheme.typography.bodySmall)
            ExternalLinkButton(
                stringResource(Res.string.word_tafseer_source),
                "https://quranenc.com/ar/browse/arabic_moyassar/${key.surah}/${key.ayah}"
            )
        }
    }
}
