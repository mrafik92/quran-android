package io.github.mrafik92.quran

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class RecitationListenerTest {
    @BeforeTest
    fun mainThread() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @AfterTest
    fun resetMainThread() = Dispatchers.resetMain()

    /** Plays [frames] of audio, then fails, as a microphone does when another app takes it. */
    private class Recording(
        private val frames: List<Float>,
        override val dispatcher: CoroutineDispatcher = Dispatchers.Default
    ) : Microphone {
        var started = false
        var closed = false
        private var at = 0

        override fun start(): Boolean = true.also { started = true }

        override suspend fun read(frame: FloatArray): Boolean {
            if (at == frames.size) return false
            frame.fill(frames[at++])
            return true
        }

        override fun close() {
            closed = true
        }
    }

    /** Hears the guide's next word in every piece, and records what it was given. */
    private class Recognizer : SpeechRecognizer {
        val finished = mutableListOf<Int>()

        override fun transcribe(audio: FloatArray, expected: List<String>, start: Int, finished: Boolean): List<HeardWord> {
            if (finished) this.finished += audio.size
            return listOf(HeardWord(expected[start], 0.9f))
        }

        override fun close() = Unit
    }

    private val frameSeconds = SpeechSegmenter.FrameSeconds

    private fun frames(seconds: Float) = generateSequence(1) { it + 1 }.first { it * frameSeconds >= seconds }

    @Test
    fun hearsAPieceAndReportsTheMicrophoneFailing() = runTest {
        // Loud speech, as the loudness fallback hears it, then a long pause.
        val audio = List(frames(2f)) { 0.2f } + List(frames(SpeechSegmenter.LongPause)) { 0f }
        val microphone = Recording(audio)
        val recognizer = Recognizer()
        val piece = CompletableDeferred<HeardPiece>()
        val failed = CompletableDeferred<Unit>()
        val previews = mutableListOf<List<HeardWord>>()
        val listener = RecitationListener(
            recognizer, null, backgroundScope, { RecitationGuide(listOf("قل", "هو"), 1) },
            onPreview = { previews += it },
            onPiece = { piece.complete(it) },
            onSilence = {},
            onError = { failed.complete(Unit) },
            microphone = { microphone }
        )
        listener.start()
        val heard = withContext(Dispatchers.Default) { withTimeout(10_000) { piece.await() } }
        withContext(Dispatchers.Default) { withTimeout(10_000) { failed.await() } }
        assertEquals(listOf(HeardWord("هو", 0.9f)), heard.words)
        assertTrue(heard.paused)
        assertEquals((frames(2f) + SpeechSegmenter.TrailFrames) * SpeechDetector.FrameSamples, recognizer.finished.single())
        assertEquals(recognizer.finished.single() / SpeechSampleRate.toFloat(), heard.timing.audioSeconds)
        listener.stop()
        assertTrue(microphone.started)
        withContext(Dispatchers.Default) { withTimeout(10_000) { while (!microphone.closed) delay(10) } }
    }

    @Test
    fun stoppingBeforeCaptureBeginsClosesTheMicrophone() = runTest {
        // The capture coroutine waits on the test's scheduler, so stopping cancels it before it runs.
        val microphone = Recording(emptyList(), StandardTestDispatcher(testScheduler))
        val listener = RecitationListener(
            Recognizer(), null, backgroundScope, { RecitationGuide.None }, {}, {}, {}, {},
            microphone = { microphone }
        )
        listener.start()
        val stopping = assertNotNull(listener.stop())
        stopping.join()
        assertFalse(microphone.started)
        assertTrue(microphone.closed)
        assertNull(listener.stop())
    }

    @Test
    fun aMicrophoneThatCantOpenIsAnError() = runTest {
        var failed = false
        RecitationListener(
            Recognizer(), null, backgroundScope, { RecitationGuide.None }, {}, {}, {}, { failed = true },
            microphone = { null }
        ).start()
        assertTrue(failed)
    }

    @Test
    fun readsTheRecognizersLines() {
        assertEquals(
            listOf(HeardWord("قُلْ", 0.5f), HeardWord("هُوَ", 0f)),
            heardWords("قُلْ\t0.5\n\nbroken\n\tlost\nهُوَ\tnot a number\n")
        )
    }
}
