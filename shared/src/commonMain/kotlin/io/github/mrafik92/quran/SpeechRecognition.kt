package io.github.mrafik92.quran

/** The sample rate of the audio the recognizer and the speech detector read: 16 kHz mono, between -1 and 1. */
const val SpeechSampleRate = 16_000

/**
 * On-device speech recognition, tarteel-ai/whisper-base-ar-quran on whisper.cpp. Audio never leaves the device.
 * One instance must be used from one thread at a time.
 */
interface SpeechRecognizer : AutoCloseable {
    /**
     * Transcribes [audio], 16 kHz mono samples between -1 and 1, or returns null when recognition fails.
     * [expected] holds the skeletons of the words the reciter should say and [start] the index of the one said
     * next. Where the recognizer is nearly undecided, it takes the expected word, and such a word's confidence is
     * low. A [finished] piece of speech is heard more carefully than a preview, which takes about twice as long.
     */
    fun transcribe(audio: FloatArray, expected: List<String>, start: Int, finished: Boolean): List<HeardWord>?
}

/** Transcribes [audio] expecting the words of [guide]. */
fun SpeechRecognizer.transcribe(audio: FloatArray, guide: RecitationGuide, finished: Boolean): List<HeardWord>? =
    transcribe(audio, guide.skeletons, guide.next, finished)

/**
 * Silero voice activity detection (MIT), which tells speech from background noise far better than loudness does.
 * It reads frames of [FrameSamples] samples in order and keeps its state between them. Use from one thread.
 */
interface SpeechDetector : AutoCloseable {
    /** The probability that [frame], the next [FrameSamples] samples, is speech, or null when detection fails. */
    fun probability(frame: FloatArray): Float?

    /** Forgets the earlier frames, for the start of a new stream of audio. */
    fun reset()

    companion object {
        /** 32 ms at [SpeechSampleRate]. */
        const val FrameSamples = 512
    }
}

/** Reads the recognizer's output, one heard word a line as `word<TAB>probability`, skipping malformed lines. */
fun heardWords(text: String): List<HeardWord> =
    text.lineSequence().filter { it.isNotEmpty() }.mapNotNull { line ->
        val tab = line.lastIndexOf('\t')
        if (tab <= 0) null else HeardWord(line.substring(0, tab), line.substring(tab + 1).toFloatOrNull() ?: 0f)
    }.toList()
