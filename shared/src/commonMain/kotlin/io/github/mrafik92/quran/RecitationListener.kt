package io.github.mrafik92.quran

import kotlinx.coroutines.CloseableCoroutineDispatcher
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withContext
import kotlin.time.TimeSource

/** How long recognition took for a piece of speech, to check the reader keeps up on a device. */
data class RecognitionTiming(val audioSeconds: Float, val seconds: Float)

/** A piece of speech the recognizer heard, and whether the reciter paused after it rather than it running long. */
class HeardPiece(val words: List<HeardWord>, val paused: Boolean, val timing: RecognitionTiming)

/**
 * The device's microphone, recording 16 kHz mono audio: AudioRecord on Android, AVAudioEngine on Apple platforms.
 * [RecitationListener] starts it, reads it from [dispatcher] and closes it, from one coroutine.
 */
interface Microphone {
    /** Where reads run: a blocking read needs an I/O thread. */
    val dispatcher: CoroutineDispatcher

    /** Starts recording, or returns false when it can't. */
    fun start(): Boolean

    /** Fills [frame] with the next samples, waiting for them, or returns false when recording failed. */
    suspend fun read(frame: FloatArray): Boolean

    /** Stops recording and frees the microphone. */
    fun close()
}

/**
 * Opens the microphone for speech, or returns null when it can't. The caller must hold the microphone permission.
 * It doesn't record until [Microphone.start].
 */
expect fun openMicrophone(): Microphone?

/** A thread of its own for the recognizer, which must be used from one thread at a time. */
internal expect fun recognitionDispatcher(): CloseableCoroutineDispatcher

/** Writes [message] to the platform's log under the tag Recitation, as a debug line when [debug] is set. */
internal expect fun recitationLog(message: String, debug: Boolean = false)

/** Whether debug lines are wanted: `adb shell setprop log.tag.Recitation DEBUG` on Android. */
internal expect fun recitationDebugLogging(): Boolean

/** [value] with [digits] decimals, as `String.format(Locale.ROOT, "%.Nf")` writes it. */
internal expect fun formatDecimal(value: Float, digits: Int): String

/**
 * Listens to the microphone, cuts the recitation into pieces of speech with [SpeechSegmenter], and has the
 * recognizer transcribe each piece, and the piece so far twice a second for a preview. The [guide] tells the
 * recognizer which words to expect, and is read on the recognition thread.
 *
 * Speech is told from noise by the [detector], or by loudness without one, and the platform's noise suppression
 * runs where the device has it. Callbacks run on the main thread.
 */
class RecitationListener(
    private val recognizer: SpeechRecognizer,
    private val detector: SpeechDetector?,
    private val scope: CoroutineScope,
    private val guide: () -> RecitationGuide,
    private val onPreview: (List<HeardWord>) -> Unit,
    private val onPiece: (HeardPiece) -> Unit,
    private val onSilence: () -> Unit,
    private val onError: () -> Unit,
    private val microphone: () -> Microphone? = ::openMicrophone
) {
    private var job: Job? = null

    /** Starts listening. The caller must hold the microphone permission. */
    fun start() {
        if (job != null) return
        detector?.reset()
        val input = microphone()
        if (input == null) {
            onError()
            return
        }
        val pieces = Channel<SpeechEvent.Speech>(Channel.UNLIMITED)
        val previews = Channel<SpeechEvent.Speech>(Channel.CONFLATED)
        val worker = recognitionDispatcher()
        // Undispatched, so the try below is entered at once and frees the thread and the microphone even when the
        // session is stopped before it runs.
        job = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            var capturing = false
            val capture = launch(input.dispatcher) {
                capturing = true
                capture(input, pieces, previews)
            }
            try {
                withContext(worker) { recognize(pieces, previews) }
            } finally {
                // Let capture finish its frame first, so a new session never shares the detector with it.
                withContext(NonCancellable) { capture.cancelAndJoin() }
                // Capture closes the microphone, unless it was cancelled before it began.
                if (!capturing) input.close()
                worker.close()
            }
        }
    }

    /**
     * Stops listening, and returns the session's job, which completes once the recognizer and the speech detector
     * are no longer in use, so they can be closed or given to another listener then. Null when it wasn't listening.
     */
    fun stop(): Job? {
        val stopping = job ?: return null
        stopping.cancel()
        job = null
        return stopping
    }

    private suspend fun recognize(pieces: Channel<SpeechEvent.Speech>, previews: Channel<SpeechEvent.Speech>) {
        var lastFinal = -1
        while (true) {
            // A finished piece goes first: select prefers the first clause when both are ready.
            val speech = select {
                pieces.onReceive { it }
                previews.onReceive { it }
            }
            if (!speech.final && speech.piece <= lastFinal) continue
            val started = TimeSource.Monotonic.markNow()
            val words = recognizer.transcribe(speech.samples, guide(), speech.final)
            val seconds = started.elapsedNow().inWholeMilliseconds / 1000f
            val audioSeconds = speech.samples.size / SpeechSampleRate.toFloat()
            if (speech.final) {
                lastFinal = speech.piece
                recitationLog("Recognized ${formatDecimal(audioSeconds, 1)} s of speech in ${formatDecimal(seconds, 2)} s")
            }
            if (recitationDebugLogging()) {
                recitationLog((if (speech.final) "piece " else "preview ") + words?.joinToString(" ") { "${it.text}(${formatDecimal(it.confidence, 2)})" }, debug = true)
            }
            withContext(Dispatchers.Main) {
                when {
                    words == null -> if (speech.final) onError()
                    speech.final -> onPiece(HeardPiece(words, speech.paused, RecognitionTiming(audioSeconds, seconds)))
                    else -> onPreview(words)
                }
            }
        }
    }

    private suspend fun capture(input: Microphone, pieces: Channel<SpeechEvent.Speech>, previews: Channel<SpeechEvent.Speech>) {
        val frame = FloatArray(SpeechDetector.FrameSamples)
        val segmenter = SpeechSegmenter()
        try {
            if (!input.start()) {
                withContext(Dispatchers.Main) { onError() }
                return
            }
            while (currentCoroutineContext().isActive) {
                if (!input.read(frame)) {
                    withContext(Dispatchers.Main) { onError() }
                    return
                }
                when (val event = segmenter.next(frame, detector?.probability(frame))) {
                    null -> Unit
                    SpeechEvent.Silence -> {
                        withContext(Dispatchers.Main) { onSilence() }
                        return
                    }
                    is SpeechEvent.Speech -> if (event.final) pieces.send(event) else previews.send(event)
                }
            }
        } finally {
            input.close()
        }
    }
}
