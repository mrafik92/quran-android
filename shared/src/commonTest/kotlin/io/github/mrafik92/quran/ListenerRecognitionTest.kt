package io.github.mrafik92.quran

import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ListenerRecognitionTest {
    private class Model : SpeechRecognizer, SpeechDetector {
        var closed = 0

        override fun transcribe(audio: FloatArray, expected: List<String>, start: Int, finished: Boolean) = emptyList<HeardWord>()
        override fun probability(frame: FloatArray) = 0f
        override fun reset() {}
        override fun close() {
            closed++
        }
    }

    @Test
    fun keepsTheModelsUntilReleased() = runTest {
        val recognizer = Model()
        val detector = Model()
        val recognition = ListenerRecognition(true, { recognizer }, { detector })
        assertTrue(recognition.prepare())
        assertTrue(recognition.prepare())
        assertEquals(0, recognizer.closed)
        recognition.release()
        assertEquals(1, recognizer.closed)
        assertEquals(1, detector.closed)
    }

    @Test
    fun freesModelsThatFinishLoadingAfterRelease() = runTest {
        val recognizer = Model()
        val detector = Model()
        lateinit var recognition: ListenerRecognition
        // The practice closes while the models load.
        recognition = ListenerRecognition(true, { recognizer.also { recognition.release() } }, { detector })
        assertFalse(recognition.prepare())
        assertEquals(1, recognizer.closed)
        assertEquals(1, detector.closed)
        recognition.release()
        assertEquals(1, recognizer.closed)
        assertEquals(1, detector.closed)
    }
}
