package io.github.mrafik92.quran

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** How a word was revealed during recitation, when not simply recited. */
internal enum class WordMark { Missed, Wrong, Prompted }

internal enum class RecitationState { Idle, Preparing, Listening }

/** One mistake from a recitation, with the word's Tanzil spelling. */
internal data class RecitationMistake(val word: ExpectedWord, val mark: WordMark, val heard: String?)

internal data class RecitationSummary(
    val recited: Int,
    val mistakes: List<RecitationMistake>,
    val prompted: Int,
    val timings: List<RecognitionTiming>
)

/**
 * Runs recitation practice: loads the recognizer, listens, and follows the reciter through the rest of the surah
 * from the next hidden word. Words revealed by hand while listening are skipped, so the reciter can continue
 * after a prompt. Mistakes are appended to a local log, keyed by word, for review scheduling.
 */
@Stable
internal class RecitationController(private val context: Context, private val scope: CoroutineScope) {
    val available = WhisperRecognizer.supported && WhisperRecognizer.hasModel(context.assets)

    var state by mutableStateOf(RecitationState.Idle)
        private set

    /** The ayah of the next word to recite, which the page follows while listening. */
    var currentAyah by mutableStateOf<VerseKey?>(null)
        private set

    var summary by mutableStateOf<RecitationSummary?>(null)

    /** What the recognizer hears, for the debugging panel. */
    val debugLog = RecitationDebugLog()

    private var recognizer: WhisperRecognizer? = null
    private var detector: SpeechDetector? = null
    private var listener: RecitationListener? = null
    /** The last session while it stops, which may still be using the recognizer and the speech detector. */
    private var stopping: Job? = null
    private var tracker: RecitationTracker? = null
    private var expected = emptyList<ExpectedWord>()
    private var revealed: () -> Set<WordRef> = { emptySet() }
    private var apply: (Set<WordRef>, Map<WordRef, WordMark>) -> Unit = { _, _ -> }
    private var onMessage: (Int) -> Unit = {}
    private var recited = 0
    private var prompted = 0
    private val mistakes = mutableListOf<RecitationMistake>()
    private val timings = mutableListOf<RecognitionTiming>()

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
        onMessage: (Int) -> Unit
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
        timings.clear()
        previewed.clear()
        debugLog.clear()
        summary = null
        state = RecitationState.Preparing
        scope.launch {
            val loaded = recognizer ?: withContext(Dispatchers.IO) {
                runCatching { WhisperRecognizer.load(context) }.getOrNull()
            }
            recognizer = loaded
            if (detector == null) detector = withContext(Dispatchers.IO) { runCatching { SpeechDetector.load(context) }.getOrNull() }
            if (state != RecitationState.Preparing) return@launch
            // A new session must not share the recognizer or the detector with the one still stopping.
            stopping?.join()
            if (state != RecitationState.Preparing) return@launch
            if (loaded == null) {
                state = RecitationState.Idle
                onMessage(R.string.recite_unavailable)
                return@launch
            }
            listener = RecitationListener(
                loaded, detector, scope, { guide }, ::preview, ::piece,
                onSilence = { finish(R.string.recite_stopped_silence) },
                onError = { finish(R.string.recite_error) }
            ).also { it.start() }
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
        val session = listener?.stop() ?: stopping
        listener = null
        stopping = null
        state = RecitationState.Idle
        currentAyah = null
        debugLog.clear()
        // Free the models' native memory once the session no longer uses them, which may be mid-transcription.
        val models = listOfNotNull<AutoCloseable>(recognizer, detector)
        recognizer = null
        detector = null
        if (session == null) models.forEach { it.close() } else session.invokeOnCompletion { models.forEach { it.close() } }
    }

    private fun finish(@StringRes message: Int?) {
        if (state == RecitationState.Idle) return
        listener?.stop()?.let { stopping = it }
        listener = null
        val listened = state == RecitationState.Listening
        state = RecitationState.Idle
        currentAyah = null
        debugLog.live = emptyList()
        debugLog.expected = null
        if (message != null) onMessage(message)
        if (listened && (recited > 0 || mistakes.isNotEmpty() || prompted > 0)) {
            summary = RecitationSummary(recited, mistakes.toList(), prompted, timings.toList())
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
        timings += piece.timing
        val current = synced() ?: return
        // A word the previews settled on was heard, even if the finished piece garbled it.
        val events = current.hear(piece.words, piece.paused).map { event ->
            if (event is RecitationEvent.Missed && event.word in previewed) RecitationEvent.Recited(event.word) else event
        }
        previewed -= events.map { it.word }.toSet()
        if (Log.isLoggable(Tag, Log.DEBUG)) Log.d(Tag, "events " + events.joinToString(" "))
        val byRef = expected.associateBy { it.ref }
        debugLog.add(debugPiece(debugLog.nextId, piece.words, events, byRef, piece.timing))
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
        val now = System.currentTimeMillis()
        val lines = entries.joinToString("") { "$now\t${it.word.ref}\t${it.mark.name}\t${it.heard.orEmpty()}\n" }
        scope.launch(Dispatchers.IO) {
            runCatching { File(context.filesDir, MistakeLog).appendText(lines) }
        }
    }

    companion object {
        private const val Tag = "Recitation"

        /** Tab-separated time, `surah:ayah:position`, mark and heard words, one mistake per line. */
        const val MistakeLog = "recitation-mistakes.tsv"
    }
}

/** The page's start and stop control for recitation, asking for the microphone first when needed. */
@Composable
internal fun ReciteButton(state: RecitationState, onStart: () -> Unit, onStop: () -> Unit, onDenied: () -> Unit) {
    val context = LocalContext.current
    var explaining by remember { mutableStateOf(false) }
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) onStart() else onDenied()
    }
    val listening = state == RecitationState.Listening
    IconToggleButton(
        checked = state != RecitationState.Idle,
        onCheckedChange = { start ->
            when {
                !start -> onStop()
                ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED -> onStart()
                else -> explaining = true
            }
        },
        colors = IconButtonDefaults.iconToggleButtonColors(
            containerColor = Color.Transparent,
            checkedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
            contentColor = MushafGold,
            checkedContentColor = MushafGold
        )
    ) {
        Box(contentAlignment = Alignment.Center) {
            if (state == RecitationState.Preparing) CircularProgressIndicator(Modifier.size(24.dp), color = MushafGold, strokeWidth = 2.dp)
            else Icon(PlayerIcons.Mic, stringResource(if (listening) R.string.recite_stop else R.string.recite))
        }
    }
    if (explaining) {
        AlertDialog(
            onDismissRequest = { explaining = false },
            title = { Text(stringResource(R.string.mic_rationale_title)) },
            text = { Text(stringResource(R.string.mic_rationale)) },
            confirmButton = {
                TextButton(onClick = {
                    explaining = false
                    request.launch(Manifest.permission.RECORD_AUDIO)
                }) { Text(stringResource(R.string.continue_action)) }
            },
            dismissButton = { TextButton(onClick = { explaining = false }) { Text(stringResource(R.string.cancel)) } }
        )
    }
}

/** What a recitation found: each mistake with its ayah, and how quickly the recognizer kept up. */
@Composable
internal fun RecitationSummaryDialog(summary: RecitationSummary, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.recite_summary_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(stringResource(
                    R.string.recite_summary_counts, arabicNumber(summary.recited),
                    arabicNumber(summary.mistakes.size), arabicNumber(summary.prompted)
                ))
                if (summary.mistakes.isEmpty()) {
                    Text(stringResource(R.string.recite_summary_clean), Modifier.padding(top = 8.dp))
                }
                summary.mistakes.forEach { mistake ->
                    val ayah = arabicNumber(mistake.word.ref.key.ayah)
                    val line = when (mistake.mark) {
                        WordMark.Wrong -> stringResource(R.string.recite_mistake_wrong, ayah, mistake.word.text, mistake.heard.orEmpty())
                        else -> stringResource(R.string.recite_mistake_missed, ayah, mistake.word.text)
                    }
                    Text(arabicSpeech(line), Modifier.padding(top = 8.dp))
                }
                val audio = summary.timings.sumOf { it.audioSeconds.toDouble() }
                val spent = summary.timings.sumOf { it.seconds.toDouble() }
                if (summary.timings.isNotEmpty()) {
                    Text(
                        stringResource(
                            R.string.recite_summary_timing, arabicDigits("%.1f".format(java.util.Locale.ROOT, spent / summary.timings.size)).replace('.', '٫'),
                            arabicDigits("%.1f".format(java.util.Locale.ROOT, audio / summary.timings.size)).replace('.', '٫')
                        ),
                        Modifier.padding(top = 12.dp),
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.done)) } }
    )
}
