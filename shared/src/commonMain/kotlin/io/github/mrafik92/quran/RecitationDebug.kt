package io.github.mrafik92.quran

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em

/** A finished piece of speech: what the recognizer heard and what the tracker decided from it. */
data class DebugPiece(
    val id: Int,
    val heard: List<HeardWord>,
    val recited: Int,
    val missed: List<String>,
    val wrong: List<Pair<String, String>>,
    /** The length of the piece's audio. */
    val audioSeconds: Float,
    /** How long recognizing it took. */
    val seconds: Float
)

/** Builds the record of a piece from the tracker's [events], with each word's Tanzil spelling from [words]. */
fun debugPiece(
    id: Int,
    heard: List<HeardWord>,
    events: List<RecitationEvent>,
    words: Map<WordRef, ExpectedWord>,
    audioSeconds: Float,
    seconds: Float
) = DebugPiece(
    id,
    heard,
    recited = events.count { it is RecitationEvent.Recited },
    missed = events.filterIsInstance<RecitationEvent.Missed>().map { words.getValue(it.word).text },
    wrong = events.filterIsInstance<RecitationEvent.Wrong>().map { words.getValue(it.word).text to it.heard },
    audioSeconds = audioSeconds,
    seconds = seconds
)

/** What the recognizer is hearing now and the latest finished pieces, newest first. */
@Stable
class RecitationDebugLog {
    var live by mutableStateOf(emptyList<HeardWord>())
    var expected by mutableStateOf<ExpectedWord?>(null)
    val pieces = mutableStateListOf<DebugPiece>()
    var nextId = 0
        private set

    /** Whether the panel shows its full record. Kept here so it holds across page turns. */
    var expanded by mutableStateOf(false)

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
 * What the recognizer hears, as one quiet line above the practice controls: the words it is hearing now, or the
 * last piece it finished. Tapping the line opens the record below it, with the word expected next and each
 * finished piece's words, decision and timing. Each word carries its confidence as a percentage as well as a
 * color. The panel sits on the paper and takes its room from the page rather than covering it, so the reciter
 * sees every line of both.
 */
@Composable
fun RecitationDebugPanel(log: RecitationDebugLog, listening: Boolean, onClose: () -> Unit) {
    if (!listening && log.pieces.isEmpty()) return
    val secondary = MaterialTheme.colorScheme.onSurfaceVariant
    val expanded = log.expanded
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth()
                .clickable(
                    onClickLabel = stringResource(if (expanded) Res.string.recite_debug_collapse else Res.string.recite_debug_expand),
                    role = Role.Button
                ) { log.expanded = !expanded }
                .heightIn(min = ReaderControlSize),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val heard = if (listening) log.live else log.pieces.firstOrNull()?.heard.orEmpty()
            Text(
                if (heard.isEmpty()) AnnotatedString(stringResource(Res.string.recite_debug_waiting)) else heardWords(heard),
                Modifier.weight(1f).padding(start = 12.dp),
                color = if (heard.isEmpty() || !listening) secondary else MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodyMedium
            )
            if (expanded) {
                IconButton(onClick = onClose) {
                    Icon(PlayerIcons.Close, stringResource(Res.string.recite_debug_close), Modifier.size(20.dp), tint = secondary)
                }
            }
            Box(Modifier.size(ReaderControlSize), contentAlignment = Alignment.Center) {
                Icon(
                    PlayerIcons.ExpandLess, stringResource(Res.string.recite_debug_title),
                    Modifier.size(20.dp).rotate(if (expanded) 180f else 0f), tint = secondary
                )
            }
        }
        if (expanded) {
            log.expected?.let { word ->
                Text(
                    stringResource(Res.string.recite_debug_expected, word.text, arabicDigits(word.ref.toString())),
                    Modifier.padding(horizontal = 12.dp).padding(bottom = 4.dp),
                    color = secondary,
                    style = MaterialTheme.typography.bodySmall
                )
            }
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = RecordHeight).padding(horizontal = 12.dp)) {
                items(log.pieces, key = { it.id }) { piece -> DebugPieceRow(piece) }
            }
            // The record scrolls, so a hairline shows where it ends and the controls begin.
            HorizontalDivider(Modifier.padding(horizontal = 12.dp), color = MaterialTheme.colorScheme.outlineVariant)
        }
    }
}

/** A finished piece: the words heard, then one line with what was decided and how long recognition took. */
@Composable
private fun DebugPieceRow(piece: DebugPiece) {
    val secondary = MaterialTheme.colorScheme.onSurfaceVariant
    val mistake = MaterialTheme.colorScheme.error
    val decision = buildAnnotatedString {
        fun part(text: String, flagged: Boolean) {
            if (length > 0) append(" · ")
            if (flagged) withStyle(SpanStyle(color = mistake)) { append(text) } else append(text)
        }
        if (piece.recited == 0 && piece.missed.isEmpty() && piece.wrong.isEmpty()) {
            part(stringResource(Res.string.recite_debug_undecided), false)
        }
        if (piece.recited > 0) part(stringResource(Res.string.recite_debug_recited, arabicNumber(piece.recited)), false)
        if (piece.missed.isNotEmpty()) part(stringResource(Res.string.recite_debug_missed, piece.missed.joinToString(" ")), true)
        piece.wrong.forEach { (word, heard) -> part(stringResource(Res.string.recite_debug_wrong, word, heard), true) }
    }
    Column(Modifier.fillMaxWidth().padding(bottom = 6.dp)) {
        Text(heardWords(piece.heard), style = MaterialTheme.typography.bodyMedium)
        Row {
            Text(decision, Modifier.weight(1f).padding(end = 12.dp), color = secondary, style = MaterialTheme.typography.bodySmall)
            Text(
                stringResource(Res.string.recite_debug_timing, debugSeconds(piece.audioSeconds), debugSeconds(piece.seconds)),
                color = secondary,
                style = MaterialTheme.typography.labelSmall
            )
        }
    }
}

private fun debugSeconds(seconds: Float) = arabicDecimal(seconds.toDouble())

/** Heard words, each followed by its confidence: plain when sure, gold when fair, and the mistake color when low. */
@Composable
private fun heardWords(words: List<HeardWord>): AnnotatedString {
    val low = MaterialTheme.colorScheme.error
    val fair = MushafGold
    val secondary = MaterialTheme.colorScheme.onSurfaceVariant
    return buildAnnotatedString {
        words.forEachIndexed { index, word ->
            if (index > 0) append("  ")
            val text = when {
                word.confidence >= SureWord -> SpanStyle()
                word.confidence >= FairWord -> SpanStyle(color = fair)
                else -> SpanStyle(color = low)
            }
            withStyle(text) { append(word.text) }
            withStyle(SpanStyle(color = secondary, fontSize = 0.7.em)) {
                append(" ")
                append(arabicNumber((word.confidence * 100).toInt()))
            }
        }
    }
}

private const val SureWord = 0.85f
private const val FairWord = 0.5f

/** Room for about three finished pieces. Older ones scroll. */
private val RecordHeight = 132.dp
