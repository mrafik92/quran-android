package io.github.mrafik92.quran

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import java.util.Locale

/** A finished piece of speech: what the recognizer heard and what the tracker decided from it. */
internal data class DebugPiece(
    val id: Int,
    val heard: List<HeardWord>,
    val recited: Int,
    val missed: List<String>,
    val wrong: List<Pair<String, String>>,
    val timing: RecognitionTiming
)

/** Builds the record of a piece from the tracker's [events], with each word's Tanzil spelling from [words]. */
internal fun debugPiece(
    id: Int,
    heard: List<HeardWord>,
    events: List<RecitationEvent>,
    words: Map<WordRef, ExpectedWord>,
    timing: RecognitionTiming
) = DebugPiece(
    id,
    heard,
    recited = events.count { it is RecitationEvent.Recited },
    missed = events.filterIsInstance<RecitationEvent.Missed>().map { words.getValue(it.word).text },
    wrong = events.filterIsInstance<RecitationEvent.Wrong>().map { words.getValue(it.word).text to it.heard },
    timing = timing
)

/** What the recognizer is hearing now and the latest finished pieces, newest first. */
@Stable
internal class RecitationDebugLog {
    var live by mutableStateOf(emptyList<HeardWord>())
    var expected by mutableStateOf<ExpectedWord?>(null)
    val pieces = mutableStateListOf<DebugPiece>()
    var nextId = 0
        private set

    fun add(piece: DebugPiece) {
        nextId = piece.id + 1
        live = emptyList()
        pieces.add(0, piece)
        if (pieces.size > MaxPieces) pieces.removeRange(MaxPieces, pieces.size)
    }

    fun clear() {
        live = emptyList()
        expected = null
        pieces.clear()
    }

    private companion object {
        const val MaxPieces = 40
    }
}

/**
 * A panel above the practice controls showing what the recognizer hears. Each word carries its confidence as a
 * percentage and a color. It takes space from the page rather than covering it, so the reciter can see both.
 */
@Composable
internal fun RecitationDebugPanel(log: RecitationDebugLog, listening: Boolean, onClose: () -> Unit) {
    if (!listening && log.pieces.isEmpty()) return
    val height = (LocalConfiguration.current.screenHeightDp * 0.3f).dp
    Surface(
        Modifier.fillMaxWidth().height(height).padding(vertical = 4.dp),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant
    ) {
        Column(Modifier.padding(start = 12.dp, end = 4.dp, bottom = 4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.recite_debug_title),
                    Modifier.weight(1f).semantics { heading() },
                    style = MaterialTheme.typography.titleSmall
                )
                IconButton(onClick = onClose) {
                    Icon(PlayerIcons.Close, stringResource(R.string.recite_debug_close))
                }
            }
            val secondary = MaterialTheme.colorScheme.onSurfaceVariant
            log.expected?.let { word ->
                Text(
                    stringResource(R.string.recite_debug_expected, word.text, arabicDigits(word.ref.toString())),
                    color = secondary,
                    style = MaterialTheme.typography.bodySmall
                )
            }
            if (listening) {
                if (log.live.isEmpty()) {
                    Text(stringResource(R.string.recite_debug_waiting), color = secondary, style = MaterialTheme.typography.bodyMedium)
                } else {
                    Text(heardWords(log.live), style = MaterialTheme.typography.bodyMedium)
                }
            }
            HorizontalDivider(Modifier.padding(vertical = 4.dp))
            LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
                items(log.pieces, key = { it.id }) { piece -> DebugPieceRow(piece) }
            }
        }
    }
}

@Composable
private fun DebugPieceRow(piece: DebugPiece) {
    val secondary = MaterialTheme.colorScheme.onSurfaceVariant
    Column(Modifier.fillMaxWidth().padding(end = 8.dp, bottom = 8.dp)) {
        Text(heardWords(piece.heard), style = MaterialTheme.typography.bodyMedium)
        if (piece.recited == 0 && piece.missed.isEmpty() && piece.wrong.isEmpty()) {
            Text(stringResource(R.string.recite_debug_undecided), color = secondary, style = MaterialTheme.typography.bodySmall)
        }
        if (piece.recited > 0) {
            Text(stringResource(R.string.recite_debug_recited, arabicNumber(piece.recited)), color = secondary, style = MaterialTheme.typography.bodySmall)
        }
        if (piece.missed.isNotEmpty()) {
            Text(
                stringResource(R.string.recite_debug_missed, piece.missed.joinToString(" ")),
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall
            )
        }
        piece.wrong.forEach { (word, heard) ->
            Text(stringResource(R.string.recite_debug_wrong, word, heard), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }
        Text(
            stringResource(R.string.recite_debug_timing, debugSeconds(piece.timing.audioSeconds), debugSeconds(piece.timing.seconds)),
            color = secondary,
            style = MaterialTheme.typography.labelSmall
        )
    }
}

private fun debugSeconds(seconds: Float) = arabicDigits("%.1f".format(Locale.ROOT, seconds)).replace('.', '٫')

/** Heard words, each followed by its confidence: plain when sure, gold when fair, and the error color when low. */
@Composable
private fun heardWords(words: List<HeardWord>): AnnotatedString {
    val sure = MaterialTheme.colorScheme.onSurface
    val low = MaterialTheme.colorScheme.error
    val secondary = MaterialTheme.colorScheme.onSurfaceVariant
    return buildAnnotatedString {
        words.forEachIndexed { index, word ->
            if (index > 0) append("  ")
            val color: Color = when {
                word.confidence >= SureWord -> sure
                word.confidence >= FairWord -> MushafGold
                else -> low
            }
            withStyle(SpanStyle(color = color)) { append(word.text) }
            withStyle(SpanStyle(color = secondary, fontSize = 0.7.em)) {
                append(" ")
                append(arabicNumber((word.confidence * 100).toInt()))
            }
        }
    }
}

private const val SureWord = 0.85f
private const val FairWord = 0.5f
