package io.github.mrafik92.quran

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.audiofx.NoiseSuppressor
import android.util.Log
import android.os.SystemClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withContext
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.sqrt

/** How long recognition took for a piece of speech, to check the reader keeps up on a device. */
internal data class RecognitionTiming(val audioSeconds: Float, val seconds: Float)

/** A piece of speech the recognizer heard, and whether the reciter paused after it rather than it running long. */
internal class HeardPiece(val words: List<HeardWord>, val paused: Boolean, val timing: RecognitionTiming)

/**
 * Listens to the microphone and cuts the recitation into pieces of speech at the reciter's pauses, then has the
 * recognizer transcribe each piece. Whisper needs a few seconds of context, so a piece ends at a pause only once
 * it is four seconds long, or after a pause of a second. While a piece is still being spoken, it is transcribed
 * twice a second for a preview, so words appear without waiting for the pause. The [guide] tells the recognizer
 * which words to expect, and is read on the recognition thread.
 *
 * Speech is told from noise by the [detector], or by loudness without one, and Android's noise suppressor runs
 * where the device has it. Silence is never sent to the recognizer, since Whisper makes up words for it.
 * Callbacks run on the main thread.
 */
internal class RecitationListener(
    private val recognizer: WhisperRecognizer,
    private val detector: SpeechDetector?,
    private val scope: CoroutineScope,
    private val guide: () -> RecitationGuide,
    private val onPreview: (List<HeardWord>) -> Unit,
    private val onPiece: (HeardPiece) -> Unit,
    private val onSilence: () -> Unit,
    private val onError: () -> Unit
) {
    private var job: Job? = null

    /** Starts listening. The caller must hold the microphone permission. */
    @SuppressLint("MissingPermission")
    fun start() {
        if (job != null) return
        val bufferSize = maxOf(
            AudioRecord.getMinBufferSize(Rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_FLOAT),
            Frame * 4 * 16
        )
        detector?.reset()
        val record = try {
            AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, Rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_FLOAT, bufferSize)
        } catch (_: Exception) {
            null
        }
        if (record == null || record.state != AudioRecord.STATE_INITIALIZED) {
            record?.release()
            onError()
            return
        }
        val pieces = Channel<Speech>(Channel.UNLIMITED)
        val previews = Channel<Speech>(Channel.CONFLATED)
        val worker = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
        job = scope.launch {
            val capture = launch(Dispatchers.IO) { capture(record, pieces, previews) }
            try {
                withContext(worker) { recognize(pieces, previews) }
            } finally {
                // Let capture finish its frame first, so a new session never shares the detector with it.
                withContext(NonCancellable) { capture.cancelAndJoin() }
                worker.close()
            }
        }
    }

    fun stop() {
        job?.cancel()
        job = null
    }

    private class Speech(val piece: Int, val samples: FloatArray, val final: Boolean, val paused: Boolean = false)

    private suspend fun recognize(pieces: Channel<Speech>, previews: Channel<Speech>) {
        var lastFinal = -1
        while (true) {
            // A finished piece goes first: select prefers the first clause when both are ready.
            val speech = select {
                pieces.onReceive { it }
                previews.onReceive { it }
            }
            if (!speech.final && speech.piece <= lastFinal) continue
            val started = SystemClock.elapsedRealtime()
            val words = recognizer.transcribe(speech.samples, guide(), speech.final)
            val seconds = (SystemClock.elapsedRealtime() - started) / 1000f
            if (speech.final) {
                lastFinal = speech.piece
                Log.i(Tag, "Recognized %.1f s of speech in %.2f s".format(Locale.ROOT, speech.samples.size / Rate.toFloat(), seconds))
            }
            if (Log.isLoggable(Tag, Log.DEBUG)) {
                Log.d(Tag, (if (speech.final) "piece " else "preview ") + words?.joinToString(" ") { "${it.text}(%.2f)".format(Locale.ROOT, it.confidence) })
            }
            withContext(Dispatchers.Main) {
                when {
                    words == null -> if (speech.final) onError()
                    speech.final -> onPiece(HeardPiece(words, speech.paused, RecognitionTiming(speech.samples.size / Rate.toFloat(), seconds)))
                    else -> onPreview(words)
                }
            }
        }
    }

    private suspend fun capture(record: AudioRecord, pieces: Channel<Speech>, previews: Channel<Speech>) {
        val frame = FloatArray(Frame)
        val preRoll = ArrayDeque<FloatArray>()
        var piece: MutableList<FloatArray>? = null
        var pieceNumber = 0
        var quietFrames = 0
        var speechFrames = 0
        var sincePreview = 0
        var silentFrames = 0
        var noise = 0.003f
        var detected = false
        val suppressor = if (NoiseSuppressor.isAvailable()) NoiseSuppressor.create(record.audioSessionId) else null
        try {
            suppressor?.enabled = true
            record.startRecording()
            while (currentCoroutineContext().isActive) {
                var read = 0
                while (read < Frame) {
                    val count = record.read(frame, read, Frame - read, AudioRecord.READ_BLOCKING)
                    if (count < 0) {
                        withContext(Dispatchers.Main) { onError() }
                        return
                    }
                    read += count
                }
                val level = sqrt(frame.fold(0f) { sum, sample -> sum + sample * sample } / Frame)
                val probability = detector?.speech(frame)
                val speaking = if (probability != null) {
                    // Hysteresis, as Silero recommends: speech starts above one threshold and lasts down to a lower one.
                    detected = probability >= if (detected) SpeechContinues else SpeechStarts
                    detected
                } else {
                    level > maxOf(noise * 3f, MinSpeechLevel)
                }
                // Follow the room's background level while nobody is speaking.
                if (!speaking) noise = (noise * 0.95f + level * 0.05f).coerceIn(0.0005f, 0.05f)
                val current = piece
                if (current == null) {
                    preRoll.addLast(frame.copyOf())
                    if (preRoll.size > PreRollFrames) preRoll.removeFirst()
                    if (speaking) {
                        piece = preRoll.toMutableList().also { preRoll.clear() }
                        quietFrames = 0
                        speechFrames = 1
                        sincePreview = 0
                        silentFrames = 0
                    } else if (++silentFrames >= SilenceTimeoutFrames) {
                        withContext(Dispatchers.Main) { onSilence() }
                        return
                    }
                    continue
                }
                current += frame.copyOf()
                if (speaking) {
                    quietFrames = 0
                    speechFrames++
                } else {
                    quietFrames++
                }
                val seconds = current.size * FrameSeconds
                val pause = quietFrames * FrameSeconds
                val ends = (pause >= PieceEndPause && seconds >= MinPieceSeconds) || pause >= LongPause
                when {
                    ends -> {
                        // Keep a little of the pause, so the last word is not clipped.
                        val keep = current.size - quietFrames + TrailFrames
                        if (speechFrames * FrameSeconds >= MinSpeechSeconds) {
                            pieces.send(Speech(pieceNumber, join(current.subList(0, keep.coerceAtMost(current.size))), final = true, paused = true))
                        }
                        pieceNumber++
                        piece = null
                    }
                    seconds >= MaxPieceSeconds -> {
                        // Cut at the quietest moment of the last three seconds, and carry the rest into a new piece.
                        val from = current.size - (3f / FrameSeconds).toInt()
                        val cut = (from until current.size).minBy { index -> current[index].fold(0f) { s, v -> s + v * v } }
                        pieces.send(Speech(pieceNumber, join(current.subList(0, cut + 1)), final = true))
                        pieceNumber++
                        val rest = current.subList(cut + 1, current.size).toMutableList()
                        piece = rest
                        speechFrames = rest.size
                        sincePreview = 0
                    }
                    ++sincePreview * FrameSeconds >= PreviewEverySeconds && seconds >= MinPreviewSeconds -> {
                        sincePreview = 0
                        previews.send(Speech(pieceNumber, join(current), false))
                    }
                }
            }
        } finally {
            try {
                record.stop()
            } catch (_: IllegalStateException) {
            }
            suppressor?.release()
            record.release()
        }
    }

    private fun join(frames: List<FloatArray>): FloatArray {
        val samples = FloatArray(frames.size * Frame)
        frames.forEachIndexed { index, frame -> frame.copyInto(samples, index * Frame) }
        return samples
    }

    private companion object {
        const val Tag = "Recitation"
        const val Rate = 16_000
        const val Frame = SpeechDetector.FrameSamples // 32 ms
        const val SpeechStarts = 0.5f
        const val SpeechContinues = 0.35f
        const val FrameSeconds = Frame / Rate.toFloat()
        const val MinSpeechLevel = 0.01f
        const val PreRollFrames = 10
        const val TrailFrames = 7
        const val PieceEndPause = 0.6f
        const val LongPause = 1f
        const val MinPieceSeconds = 4f
        const val MaxPieceSeconds = 24f
        const val MinSpeechSeconds = 0.4f
        const val PreviewEverySeconds = 0.5f
        const val MinPreviewSeconds = 0.6f
        const val SilenceTimeoutFrames = (20f / FrameSeconds).toInt()
    }
}
