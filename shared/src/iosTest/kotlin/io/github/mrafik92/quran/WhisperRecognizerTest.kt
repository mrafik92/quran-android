package io.github.mrafik92.quran

import okio.Path
import okio.Path.Companion.toPath
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.fail
import kotlin.time.TimeSource

/**
 * Runs the recognizer and speech detector through cinterop in the simulator, on the recordings in
 * scripts/recitation_host/cases.txt, as the app would: the detector and [SpeechSegmenter] cut each recording into
 * pieces of speech, and the recognizer must hear the ayah's words in order. Needs the local models in
 * app/src/main/assets/recitation-local/, and passes over its checks with a message without them, as on CI.
 */
class WhisperRecognizerTest {
    private val models = TestAssetsPath.toPath() / "recitation-local"
    private val recognizerModel = models / "ggml-base-ar-quran-q8_0.bin"
    private val detectorModel = models / "ggml-silero-v6.2.0.bin"
    private val host = TestRecitationHostPath.toPath()

    private class Case(val reciter: String, val surah: Int, val ayah: Int, val skeletons: List<String>) {
        override fun toString() = "$reciter $surah:$ayah"
    }

    private fun cases(): List<Case> =
        SystemFiles.read(host / "cases.txt") { generateSequence { readUtf8Line() }.toList() }
            .filter { it.isNotBlank() && !it.startsWith("#") }
            .map { line ->
                val fields = line.trim().split(Regex("\\s+"))
                Case(fields[0], fields[1].toInt(), fields[2].toInt(), fields.drop(3))
            }

    private fun recording(case: Case): Path {
        val name = case.surah.toString().padStart(3, '0') + case.ayah.toString().padStart(3, '0')
        return host / "build" / "audio" / "${case.reciter}-$name.f32"
    }

    /** Raw little-endian float32 samples, as ffmpeg writes them. */
    private fun samples(path: Path): FloatArray {
        val bytes = SystemFiles.read(path) { readByteArray() }
        return FloatArray(bytes.size / 4) { index ->
            val at = index * 4
            Float.fromBits(
                (bytes[at].toInt() and 0xFF) or ((bytes[at + 1].toInt() and 0xFF) shl 8) or
                    ((bytes[at + 2].toInt() and 0xFF) shl 16) or ((bytes[at + 3].toInt() and 0xFF) shl 24)
            )
        }
    }

    private fun modelsPresent(): Boolean {
        val present = SystemFiles.exists(recognizerModel) && SystemFiles.exists(detectorModel)
        if (!present) println("Skipping the recognizer test: the models are not in $models. AGENTS.md explains how to make them.")
        return present
    }

    @Test
    fun runsOnThisCpu() {
        assertTrue(WhisperRecognizer.supported, "the simulator on Apple silicon has the dot product and half precision")
    }

    @Test
    fun aMissingModelLoadsAsNull() {
        assertNull(WhisperRecognizer.load("/nonexistent/model.bin"))
        assertNull(SileroDetector.load("/nonexistent/vad.bin"))
        assertNull(WhisperRecognizer.load(platform.Foundation.NSBundle.mainBundle))
    }

    @Test
    fun hearsTheRecordingsThroughTheSegmenter() {
        if (!modelsPresent()) return
        val recognizer = assertNotNull(WhisperRecognizer.load(recognizerModel.toString()), "the recognizer loads")
        val detector = assertNotNull(SileroDetector.load(detectorModel.toString()), "the detector loads")
        try {
            var heardAny = false
            for (case in cases()) {
                val path = recording(case)
                if (!SystemFiles.exists(path)) {
                    println("Skipping $case: $path is missing. Run scripts/test_recitation_host.sh --fetch-only.")
                    continue
                }
                heardAny = true
                val audio = samples(path)
                val pieces = segment(audio, detector)
                assertTrue(pieces.isNotEmpty(), "$case: the detector finds speech")
                val heard = pieces.flatMap { piece ->
                    timed("$case: piece", piece) {
                        assertNotNull(recognizer.transcribe(piece, case.skeletons, 0, finished = true), "$case: a piece is transcribed")
                    }
                }
                println("$case: ${pieces.size} piece(s), heard ${heard.joinToString(" ") { it.text }}")
                assertInOrder(case, heard)
                // The whole recording at once, as scripts/test_recitation_host.sh times it on the Mac.
                timed("$case: whole recording", audio) { assertNotNull(recognizer.transcribe(audio, case.skeletons, 0, finished = true)) }

                // A preview of the first half, and an unguided transcription, both work.
                assertNotNull(recognizer.transcribe(audio.copyOf(audio.size / 2), case.skeletons, 0, finished = false))
                assertNotNull(recognizer.transcribe(audio, emptyList(), 0, finished = true))
            }
            if (!heardAny) println("Skipping the recognizer test: no recordings were fetched.")
        } finally {
            recognizer.close()
            detector.close()
        }
        assertFailsClosed(recognizer)
    }

    @Test
    fun theDetectorTellsSilenceFromSpeech() {
        if (!modelsPresent()) return
        val detector = assertNotNull(SileroDetector.load(detectorModel.toString()))
        try {
            val silence = FloatArray(SpeechDetector.FrameSamples)
            val quiet = (1..8).minOf { assertNotNull(detector.probability(silence)) }
            assertTrue(quiet < 0.2f, "silence is not speech: $quiet")
            val case = cases().firstOrNull { SystemFiles.exists(recording(it)) } ?: return
            detector.reset()
            val audio = samples(recording(case))
            val frames = audio.size / SpeechDetector.FrameSamples
            val probabilities = (0 until frames).map { frame ->
                val start = frame * SpeechDetector.FrameSamples
                assertNotNull(detector.probability(audio.copyOfRange(start, start + SpeechDetector.FrameSamples)))
            }
            assertTrue(probabilities.max() > 0.8f && probabilities.count { it > 0.5f } * 3 > frames, "$case is mostly speech")
        } finally {
            detector.close()
        }
        assertNull(detector.probability(FloatArray(SpeechDetector.FrameSamples)), "a closed detector fails")
    }

    /** Runs [transcribe] on [audio] and prints how long it took, in the words of the app's log. */
    private fun <T> timed(what: String, audio: FloatArray, transcribe: () -> T): T {
        val started = TimeSource.Monotonic.markNow()
        val result = transcribe()
        val seconds = started.elapsedNow().inWholeMilliseconds / 1000f
        println("$what: recognized ${formatDecimal(audio.size / SpeechSampleRate.toFloat(), 1)} s of speech in ${formatDecimal(seconds, 2)} s")
        return result
    }

    /** The pieces of speech [SpeechSegmenter] cuts from [audio] and two seconds of silence after it. */
    private fun segment(audio: FloatArray, detector: SpeechDetector): List<FloatArray> {
        val frame = SpeechDetector.FrameSamples
        val padded = audio.copyOf((audio.size / frame + (2 * SpeechSampleRate) / frame) * frame)
        val segmenter = SpeechSegmenter()
        detector.reset()
        return (0 until padded.size / frame).mapNotNull { index ->
            val samples = padded.copyOfRange(index * frame, (index + 1) * frame)
            (segmenter.next(samples, detector.probability(samples)) as? SpeechEvent.Speech)?.takeIf { it.final }?.samples
        }
    }

    /** Every expected skeleton must be heard, in order, as the host test checks. */
    private fun assertInOrder(case: Case, heard: List<HeardWord>) {
        val skeletons = heard.map { recitationSkeleton(it.text) }
        var at = 0
        for (expected in case.skeletons) {
            while (at < skeletons.size && skeletons[at] != expected) at++
            if (at == skeletons.size) fail("$case: $expected is not heard in order in $skeletons")
            at++
        }
        assertTrue(heard.all { it.confidence in 0f..1f }, "$case: each word has a probability")
    }

    private fun assertFailsClosed(recognizer: WhisperRecognizer) {
        val failure = runCatching { recognizer.transcribe(FloatArray(SpeechDetector.FrameSamples), emptyList(), 0, true) }
        assertEquals("Recognizer closed", failure.exceptionOrNull()?.message)
    }
}
