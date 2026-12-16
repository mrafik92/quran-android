package io.github.mrafik92.quran

import org.jetbrains.compose.resources.StringResource
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import okio.buffer
import okio.use
import kotlin.concurrent.Volatile

/** One mistake from a recitation, with the word's Tanzil spelling. */
data class RecitationMistake(val word: ExpectedWord, val mark: WordMark, val heard: String?)

data class RecitationSummary(
    val recited: Int,
    val mistakes: List<RecitationMistake>,
    val prompted: Int,
    /** How many pieces of speech the recognizer finished. */
    val pieces: Int,
    /** The length of those pieces' audio, added up. */
    val audioSeconds: Double,
    /** How long recognizing them took, added up. */
    val seconds: Double
)

/**
 * Runs recitation practice: loads the recognizer, listens, and follows the reciter through the rest of the surah
 * from the next hidden word. Words revealed by hand while listening are skipped, so the reciter can continue
 * after a prompt. Mistakes are appended to a local log, keyed by word, for review scheduling.
 */
@Stable
class RecitationController(
    private val platform: QuranPlatform,
    private val scope: CoroutineScope
) {
    private val recognition = platform.recognition

    val available = recognition.available

    var state by mutableStateOf(RecitationState.Idle)
        private set

    /** The ayah of the next word to recite, which the page follows while listening. */
    var currentAyah by mutableStateOf<VerseKey?>(null)
        private set

    var summary by mutableStateOf<RecitationSummary?>(null)

    /** What the recognizer hears, for the debugging panel. */
    val debugLog = RecitationDebugLog()

    private var listener: RecitationRecognition.Listening? = null
    private var tracker: RecitationTracker? = null
    private var expected = emptyList<ExpectedWord>()
    private var revealed: () -> Set<WordRef> = { emptySet() }
    private var apply: (Set<WordRef>, Map<WordRef, WordMark>) -> Unit = { _, _ -> }
    private var onMessage: (StringResource) -> Unit = {}
    private var recited = 0
    private var prompted = 0
    private val mistakes = mutableListOf<RecitationMistake>()
    private var pieces = 0
    private var audioSeconds = 0.0
    private var recognitionSeconds = 0.0

    private var lexicon: Set<String>? = null

    /** The words the recognizer should expect next, read on its thread. */
    @Volatile
    private var guide = RecitationGuide.None

    private fun lexicon(quran: Quran) = lexicon ?: recitationLexicon(quran.verses.values.flatten()).also { lexicon = it }

    /** Words shown by previews that the tracker hasn't decided yet, which it does as finished pieces reach them. */
    private val previewed = mutableSetOf<WordRef>()

    /**
     * Starts listening from [from]. [revealed] reads the practice's revealed words, and [apply] receives the new
     * revealed set and any new marks.
     */
    fun start(
        quran: Quran,
        from: WordRef,
        revealed: () -> Set<WordRef>,
        apply: (Set<WordRef>, Map<WordRef, WordMark>) -> Unit,
        onMessage: (StringResource) -> Unit
    ) {
        if (state != RecitationState.Idle) return
        expected = recitationWords(quran, from)
        tracker = RecitationTracker(expected, lexicon(quran))
        this.revealed = revealed
        this.apply = apply
        this.onMessage = onMessage
        recited = 0
        prompted = 0
        mistakes.clear()
        pieces = 0
        audioSeconds = 0.0
        recognitionSeconds = 0.0
        previewed.clear()
        debugLog.clear()
        summary = null
        state = RecitationState.Preparing
        scope.launch {
            val ready = recognition.prepare()
            if (state != RecitationState.Preparing) return@launch
            if (!ready) {
                state = RecitationState.Idle
                onMessage(Res.string.recite_unavailable)
                return@launch
            }
            listener = recognition.listen(
                scope, { guide }, ::preview,
                ::piece,
                onSilence = { finish(Res.string.recite_stopped_silence) },
                onError = { finish(Res.string.recite_error) },
                onEnded = { finish(null) }
            )
            state = RecitationState.Listening
            follow()
        }
    }

    /** Follows the reciter from [from] instead, keeping the microphone on, after they chose another ayah. */
    fun retarget(quran: Quran, from: WordRef) {
        if (state == RecitationState.Idle) return
        expected = recitationWords(quran, from)
        tracker = RecitationTracker(expected, lexicon(quran))
        previewed.clear()
        follow()
    }

    /** Counts words revealed by hand while listening. */
    fun notePrompted(count: Int) {
        if (state == RecitationState.Listening) prompted += count
    }

    fun stop() = finish(null)

    /** Stops listening and frees the model's memory. */
    fun release() {
        listener?.stop()
        listener = null
        state = RecitationState.Idle
        currentAyah = null
        debugLog.clear()
        recognition.release()
    }

    private fun finish(message: StringResource?) {
        if (state == RecitationState.Idle) return
        listener?.stop()
        listener = null
        val listened = state == RecitationState.Listening
        state = RecitationState.Idle
        currentAyah = null
        debugLog.live = emptyList()
        debugLog.expected = null
        if (message != null) onMessage(message)
        if (listened && (recited > 0 || mistakes.isNotEmpty() || prompted > 0)) {
            summary = RecitationSummary(recited, mistakes.toList(), prompted, pieces, audioSeconds, recognitionSeconds)
        }
    }

    /**
     * Continues from the first expected word that is still hidden or only previewed, so the finished piece is
     * matched from where it began rather than from where its preview got to.
     */
    private fun synced(): RecitationTracker? {
        val current = tracker ?: return null
        val shown = revealed() - previewed
        val next = expected.indexOfFirst { it.ref !in shown }
        current.moveTo(if (next < 0) expected.size else next)
        return current
    }

    private fun preview(words: List<HeardWord>) {
        debugLog.live = words
        val current = synced() ?: return
        val reveal = current.preview(words)
        if (reveal.isNotEmpty()) {
            previewed += reveal.filterNot { it in revealed() }
            apply(revealed() + reveal, emptyMap())
        }
        follow()
    }

    private fun piece(piece: HeardPiece) {
        val words = piece.words
        val audio = piece.timing.audioSeconds
        val seconds = piece.timing.seconds
        pieces++
        audioSeconds += audio.toDouble()
        recognitionSeconds += seconds.toDouble()
        val current = synced() ?: return
        // A word the previews settled on was heard, even if the finished piece garbled it.
        val events = current.hear(words, piece.paused).map { event ->
            if (event is RecitationEvent.Missed && event.word in previewed) RecitationEvent.Recited(event.word) else event
        }
        previewed -= events.map { it.word }.toSet()
        platform.logRecitation { "events " + events.joinToString(" ") }
        val byRef = expected.associateBy { it.ref }
        debugLog.add(debugPiece(debugLog.nextId, words, events, byRef, audio, seconds))
        val marks = mutableMapOf<WordRef, WordMark>()
        events.forEach { event ->
            when (event) {
                is RecitationEvent.Recited -> recited++
                is RecitationEvent.Missed -> marks[event.word] = WordMark.Missed
                is RecitationEvent.Wrong -> marks[event.word] = WordMark.Wrong
            }
        }
        val newMistakes = events.filterNot { it is RecitationEvent.Recited }.map { event ->
            RecitationMistake(byRef.getValue(event.word), marks.getValue(event.word), (event as? RecitationEvent.Wrong)?.heard)
        }
        mistakes += newMistakes
        if (newMistakes.isNotEmpty()) log(newMistakes)
        if (events.isNotEmpty()) apply(revealed() + events.map { it.word }, marks)
        if (current.finished) finish(null) else follow()
    }

    private fun follow() {
        val shown = revealed()
        currentAyah = expected.firstOrNull { it.ref !in shown }?.ref?.key
        debugLog.expected = tracker?.let { expected.getOrNull(it.cursor) }
        guide = synced()?.guide() ?: RecitationGuide.None
    }

    private fun log(entries: List<RecitationMistake>) {
        val now = currentTimeMillis()
        val lines = entries.joinToString("") { "$now\t${it.word.ref}\t${it.mark.name}\t${it.heard.orEmpty()}\n" }
        val file = platform.filesDirectory / MistakeLog
        scope.launch(IoDispatcher) {
            // Kotlin/Native's okio throws its own IOException, so catch whatever the write throws.
            try {
                SystemFiles.appendingSink(file).buffer().use { it.writeUtf8(lines) }
            } catch (_: Exception) {
            }
        }
    }

    companion object {
        /** Tab-separated time, `surah:ayah:position`, mark and heard words, one mistake per line. */
        const val MistakeLog = "recitation-mistakes.tsv"
    }
}

/** What a recitation found: each mistake with its ayah, and how quickly the recognizer kept up. */
@Composable
fun RecitationSummaryDialog(summary: RecitationSummary, onDismiss: () -> Unit) {
    DismissOnBack(onDismiss = onDismiss)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.recite_summary_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(stringResource(
                    Res.string.recite_summary_counts, arabicNumber(summary.recited),
                    arabicNumber(summary.mistakes.size), arabicNumber(summary.prompted)
                ))
                if (summary.mistakes.isEmpty()) {
                    Text(stringResource(Res.string.recite_summary_clean), Modifier.padding(top = 8.dp))
                }
                summary.mistakes.forEach { mistake ->
                    val ayah = arabicNumber(mistake.word.ref.key.ayah)
                    val line = when (mistake.mark) {
                        WordMark.Wrong -> stringResource(Res.string.recite_mistake_wrong, ayah, mistake.word.text, mistake.heard.orEmpty())
                        else -> stringResource(Res.string.recite_mistake_missed, ayah, mistake.word.text)
                    }
                    Text(arabicSpeech(line), Modifier.padding(top = 8.dp))
                }
                if (summary.pieces > 0) {
                    Text(
                        stringResource(
                            Res.string.recite_summary_timing, arabicDecimal(summary.seconds / summary.pieces),
                            arabicDecimal(summary.audioSeconds / summary.pieces)
                        ),
                        Modifier.padding(top = 12.dp),
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.done)) } }
    )
}
