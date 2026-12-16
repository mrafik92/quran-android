package io.github.mrafik92.quran

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.withContext

/**
 * [RecitationRecognition] with the shared [RecitationListener], for a platform that gives the recognizer, the
 * speech detector and the microphone. [loadRecognizer] and [loadDetector] block, and run on [IoDispatcher]. Call
 * from the main thread.
 */
class ListenerRecognition(
    override val available: Boolean,
    private val loadRecognizer: () -> SpeechRecognizer?,
    private val loadDetector: () -> SpeechDetector?,
    private val microphone: () -> Microphone? = ::openMicrophone
) : RecitationRecognition {
    private var recognizer: SpeechRecognizer? = null
    private var detector: SpeechDetector? = null

    /** The last session while it stops, which may still be using the recognizer and the speech detector. */
    private var stopping: Job? = null

    /** The session listening now, and how to tell its owner that the platform ended it. */
    private var current: Pair<RecitationListener, () -> Unit>? = null

    override suspend fun prepare(): Boolean {
        val loaded = recognizer ?: withContext(IoDispatcher) { runCatching { loadRecognizer() }.getOrNull() }
        recognizer = loaded
        if (detector == null) detector = withContext(IoDispatcher) { runCatching { loadDetector() }.getOrNull() }
        // A new session must not share the recognizer or the detector with the one still stopping.
        stopping?.join()
        return loaded != null && recognizer === loaded
    }

    override fun listen(
        scope: CoroutineScope,
        guide: () -> RecitationGuide,
        onPreview: (List<HeardWord>) -> Unit,
        onPiece: (HeardPiece) -> Unit,
        onSilence: () -> Unit,
        onError: () -> Unit,
        onEnded: () -> Unit
    ): RecitationRecognition.Listening {
        val loaded = checkNotNull(recognizer) { "Listening before the recognizer was prepared" }
        val listener = RecitationListener(loaded, detector, scope, guide, onPreview, onPiece, onSilence, onError, microphone)
        current = listener to onEnded
        listener.start()
        return RecitationRecognition.Listening { stop(listener) }
    }

    /** Ends the session listening now, if any, and tells its owner, as when the app leaves the screen. */
    fun end() {
        val (listener, onEnded) = current ?: return
        stop(listener)
        onEnded()
    }

    private fun stop(listener: RecitationListener) {
        if (current?.first === listener) current = null
        listener.stop()?.let { stopping = it }
    }

    override fun release() {
        val session = stopping
        stopping = null
        // Free the models' native memory once the session no longer uses them, which may be mid-transcription.
        val models = listOfNotNull<AutoCloseable>(recognizer, detector)
        recognizer = null
        detector = null
        if (session == null) models.forEach { it.close() } else session.invokeOnCompletion { models.forEach { it.close() } }
    }
}
