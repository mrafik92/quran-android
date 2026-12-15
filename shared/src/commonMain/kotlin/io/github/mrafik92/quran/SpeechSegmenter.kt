package io.github.mrafik92.quran

import kotlin.math.sqrt

/** What [SpeechSegmenter] makes of the microphone's audio. */
sealed interface SpeechEvent {
    /**
     * A piece of speech, numbered from 0. A [final] piece is finished and goes to the recognizer once, and
     * [paused] says whether the reciter paused after it rather than it running long. A preview is the piece so far,
     * while it is still being spoken, and carries the number of the piece it will become.
     */
    class Speech(val piece: Int, val samples: FloatArray, val final: Boolean, val paused: Boolean = false) : SpeechEvent

    /** Nobody spoke for [SpeechSegmenter.SilenceTimeoutFrames] frames, which ends the session. */
    data object Silence : SpeechEvent
}

/**
 * Cuts the microphone's audio into pieces of speech at the reciter's pauses, one frame of
 * [SpeechDetector.FrameSamples] samples at a time. Whisper needs a few seconds of context, so a piece ends at a
 * pause only once it is four seconds long, or after a pause of a second. While a piece is still being spoken, it is
 * offered twice a second as a preview, so words appear without waiting for the pause.
 *
 * Speech is told from noise by the speech detector's probability, or by loudness when there is none. Silence never
 * makes a piece, since Whisper makes up words for it. It has no clock or threads of its own, so tests can feed it.
 */
class SpeechSegmenter {
    private val preRoll = ArrayDeque<FloatArray>()
    private var piece: MutableList<FloatArray>? = null
    private var pieceNumber = 0
    private var quietFrames = 0
    private var speechFrames = 0
    private var sincePreview = 0
    private var silentFrames = 0
    private var noise = 0.003f
    private var detected = false

    /**
     * Takes the next [frame] and the speech detector's [probability] that it is speech, null when there is no
     * detector or it failed, and returns a piece, a preview or the end of the session when one is due. The frame
     * is copied, so the caller may reuse it.
     */
    fun next(frame: FloatArray, probability: Float?): SpeechEvent? {
        val level = sqrt(frame.fold(0f) { sum, sample -> sum + sample * sample } / Frame)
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
                return SpeechEvent.Silence
            }
            return null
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
        return when {
            ends -> {
                // Keep a little of the pause, so the last word is not clipped.
                val keep = current.size - quietFrames + TrailFrames
                val number = pieceNumber++
                piece = null
                if (speechFrames * FrameSeconds >= MinSpeechSeconds) {
                    SpeechEvent.Speech(number, join(current.subList(0, keep.coerceAtMost(current.size))), final = true, paused = true)
                } else {
                    null
                }
            }
            seconds >= MaxPieceSeconds -> {
                // Cut at the quietest moment of the last three seconds, and carry the rest into a new piece.
                val from = current.size - (3f / FrameSeconds).toInt()
                val cut = (from until current.size).minBy { index -> current[index].fold(0f) { s, v -> s + v * v } }
                val finished = SpeechEvent.Speech(pieceNumber++, join(current.subList(0, cut + 1)), final = true)
                val rest = current.subList(cut + 1, current.size).toMutableList()
                piece = rest
                speechFrames = rest.size
                sincePreview = 0
                finished
            }
            ++sincePreview * FrameSeconds >= PreviewEverySeconds && seconds >= MinPreviewSeconds -> {
                sincePreview = 0
                SpeechEvent.Speech(pieceNumber, join(current), final = false)
            }
            else -> null
        }
    }

    private fun join(frames: List<FloatArray>): FloatArray {
        val samples = FloatArray(frames.size * Frame)
        frames.forEachIndexed { index, frame -> frame.copyInto(samples, index * Frame) }
        return samples
    }

    companion object {
        private const val Frame = SpeechDetector.FrameSamples
        const val FrameSeconds = Frame / SpeechSampleRate.toFloat()
        const val SpeechStarts = 0.5f
        const val SpeechContinues = 0.35f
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
