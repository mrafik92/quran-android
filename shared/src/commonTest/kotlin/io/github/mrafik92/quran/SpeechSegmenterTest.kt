package io.github.mrafik92.quran

import io.github.mrafik92.quran.SpeechSegmenter.Companion.FrameSeconds
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SpeechSegmenterTest {
    private val frameSize = SpeechDetector.FrameSamples

    /** A frame whose every sample is [value], so a piece's frames can be told apart. */
    private fun frame(value: Float) = FloatArray(frameSize) { value }

    /** The number of frames that last at least [seconds]. */
    private fun frames(seconds: Float) = generateSequence(1) { it + 1 }.first { it * FrameSeconds >= seconds }

    /** Feeds [count] frames of [value] with the detector's [probability], and returns what came out. */
    private fun SpeechSegmenter.feed(count: Int, value: Float, probability: Float?): List<SpeechEvent> =
        (1..count).mapNotNull { next(frame(value), probability) }

    private fun List<SpeechEvent>.finals() = filterIsInstance<SpeechEvent.Speech>().filter { it.final }
    private fun List<SpeechEvent>.previews() = filterIsInstance<SpeechEvent.Speech>().filterNot { it.final }

    @Test
    fun twentySecondsOfSilenceEndTheSession() {
        val segmenter = SpeechSegmenter()
        assertTrue(segmenter.feed(SpeechSegmenter.SilenceTimeoutFrames - 1, 0f, 0f).isEmpty())
        assertEquals(SpeechEvent.Silence, segmenter.next(frame(0f), 0f))
    }

    @Test
    fun speechResetsTheSilenceTimeout() {
        val segmenter = SpeechSegmenter()
        segmenter.feed(SpeechSegmenter.SilenceTimeoutFrames - 1, 0f, 0f)
        // A cough too short to recognize still counts as someone speaking.
        segmenter.feed(3, 0.1f, 0.9f)
        // The cough is dropped once the pause is long, and the silence counts from there.
        val events = segmenter.feed(frames(SpeechSegmenter.LongPause) + SpeechSegmenter.SilenceTimeoutFrames - 1, 0f, 0f)
        assertTrue(events.none { it == SpeechEvent.Silence || (it as SpeechEvent.Speech).final }, "$events")
        assertEquals(SpeechEvent.Silence, segmenter.next(frame(0f), 0f))
    }

    @Test
    fun aPieceEndsAtAShortPauseOnceItIsFourSecondsLong() {
        val segmenter = SpeechSegmenter()
        val preRoll = SpeechSegmenter.PreRollFrames
        // The quiet frames before speech carry their index, to check the piece keeps the last ten of them.
        (1..preRoll + 5).forEach { assertNull(segmenter.next(frame(-it / 1000f), 0f)) }
        val spoken = frames(SpeechSegmenter.MinPieceSeconds)
        val speech = segmenter.feed(spoken, 0.1f, 0.9f)
        assertTrue(speech.finals().isEmpty())
        val pause = frames(SpeechSegmenter.PieceEndPause)
        val after = segmenter.feed(pause, 0f, 0f)
        val piece = after.finals().single()
        assertEquals(after.last(), piece, "the pause's last frame ends the piece")
        assertEquals(0, piece.piece)
        assertTrue(piece.paused)
        // Ten frames lead in: nine before the speech and its first frame.
        assertEquals((preRoll - 1 + spoken + SpeechSegmenter.TrailFrames) * frameSize, piece.samples.size)
        assertEquals(-7 / 1000f, piece.samples.first())
        assertEquals(-15 / 1000f, piece.samples[(preRoll - 1) * frameSize - 1])
        assertEquals(0.1f, piece.samples[(preRoll - 1) * frameSize])
        assertEquals(0f, piece.samples.last())
    }

    @Test
    fun aShortPieceWaitsForALongPause() {
        val segmenter = SpeechSegmenter()
        segmenter.feed(frames(2f), 0.1f, 0.9f)
        assertTrue(segmenter.feed(frames(SpeechSegmenter.PieceEndPause), 0f, 0f).finals().isEmpty())
        val rest = segmenter.feed(frames(SpeechSegmenter.LongPause) - frames(SpeechSegmenter.PieceEndPause), 0f, 0f)
        val piece = rest.finals().single()
        assertEquals((1 + frames(2f) - 1 + SpeechSegmenter.TrailFrames) * frameSize, piece.samples.size)
    }

    @Test
    fun tooLittleSpeechIsDroppedButNumbered() {
        val segmenter = SpeechSegmenter()
        val short = frames(SpeechSegmenter.MinSpeechSeconds) - 1
        assertTrue(segmenter.feed(short, 0.1f, 0.9f).isEmpty())
        assertTrue(segmenter.feed(frames(SpeechSegmenter.LongPause), 0f, 0f).finals().isEmpty())
        segmenter.feed(frames(1f), 0.1f, 0.9f)
        val piece = segmenter.feed(frames(SpeechSegmenter.LongPause), 0f, 0f).finals().single()
        assertEquals(1, piece.piece)
    }

    @Test
    fun speechStartsAboveOneThresholdAndLastsDownToALowerOne() {
        val segmenter = SpeechSegmenter()
        // Between the two thresholds, speech doesn't start, so nothing is heard and the silence counts on.
        segmenter.feed(SpeechSegmenter.SilenceTimeoutFrames - 1, 0.1f, 0.4f)
        assertEquals(SpeechEvent.Silence, segmenter.next(frame(0.1f), 0.4f))

        val listening = SpeechSegmenter()
        listening.feed(1, 0.1f, SpeechSegmenter.SpeechStarts)
        // Once started, the same probability is still speech, so the piece runs past the long pause.
        assertTrue(listening.feed(frames(2f), 0.1f, 0.4f).finals().isEmpty())
        val piece = listening.feed(frames(SpeechSegmenter.LongPause), 0.1f, 0.3f).finals().single()
        assertEquals((1 + frames(2f) + SpeechSegmenter.TrailFrames) * frameSize, piece.samples.size)
    }

    @Test
    fun withoutADetectorLoudnessAboveTheRoomsNoiseIsSpeech() {
        val segmenter = SpeechSegmenter()
        // A steady hum the level follows, then a voice well above it.
        assertTrue(segmenter.feed(100, 0.004f, null).isEmpty())
        assertTrue(segmenter.feed(frames(2f), 0.005f, null).isEmpty(), "a level near the noise is not speech")
        segmenter.feed(frames(2f), 0.2f, null)
        val piece = segmenter.feed(frames(SpeechSegmenter.LongPause), 0.004f, null).finals().single()
        assertEquals((SpeechSegmenter.PreRollFrames + frames(2f) - 1 + SpeechSegmenter.TrailFrames) * frameSize, piece.samples.size)
    }

    @Test
    fun aFailedDetectionFallsBackToLoudnessForThatFrame() {
        val segmenter = SpeechSegmenter()
        segmenter.feed(frames(2f), 0.2f, null)
        val piece = segmenter.feed(frames(SpeechSegmenter.LongPause), 0f, 0f).finals().single()
        assertEquals((frames(2f) + SpeechSegmenter.TrailFrames) * frameSize, piece.samples.size)
    }

    @Test
    fun previewsComeTwiceASecondOnceThereIsEnoughSpeech() {
        val segmenter = SpeechSegmenter()
        val events = segmenter.feed(frames(3f), 0.1f, 0.9f)
        val previews = events.previews()
        assertEquals(events, previews)
        val every = frames(SpeechSegmenter.PreviewEverySeconds)
        val first = frames(SpeechSegmenter.MinPreviewSeconds)
        assertEquals((frames(3f) - first) / every + 1, previews.size)
        assertTrue(previews.all { it.piece == 0 })
        assertEquals(first * frameSize, previews.first().samples.size)
        previews.zipWithNext { a, b -> assertEquals(every * frameSize, b.samples.size - a.samples.size) }
    }

    @Test
    fun noPreviewBeforeSixTenthsOfASecond() {
        val segmenter = SpeechSegmenter()
        assertTrue(segmenter.feed(frames(SpeechSegmenter.MinPreviewSeconds) - 1, 0.1f, 0.9f).isEmpty())
    }

    @Test
    fun aLongPieceIsCutAtItsQuietestMomentAndTheRestCarriesOn() {
        val segmenter = SpeechSegmenter()
        val quiet = frames(SpeechSegmenter.MaxPieceSeconds) - frames(1f)
        val events = mutableListOf<SpeechEvent>()
        var index = 0
        while (events.finals().isEmpty()) {
            segmenter.next(frame(if (index == quiet) 0.01f else 0.1f), 0.9f)?.let(events::add)
            index++
        }
        val cut = events.finals().single()
        assertEquals(frames(SpeechSegmenter.MaxPieceSeconds), index)
        assertEquals(0, cut.piece)
        assertEquals(false, cut.paused)
        assertEquals((quiet + 1) * frameSize, cut.samples.size)
        assertEquals(0.01f, cut.samples.last())

        // The rest is the next piece, which ends at a pause and keeps the frames after the cut.
        val rest = index - quiet - 1
        val more = segmenter.feed(frames(5f), 0.1f, 0.9f)
        assertTrue(more.previews().all { it.piece == 1 })
        val next = segmenter.feed(frames(SpeechSegmenter.PieceEndPause), 0f, 0f).finals().single()
        assertEquals(1, next.piece)
        assertEquals((rest + frames(5f) + SpeechSegmenter.TrailFrames) * frameSize, next.samples.size)
    }

    @Test
    fun theFrameIsCopied() {
        val segmenter = SpeechSegmenter()
        val reused = frame(0.1f)
        repeat(frames(1f)) { segmenter.next(reused, 0.9f) }
        reused.fill(0f)
        val piece = segmenter.feed(frames(SpeechSegmenter.LongPause), 0f, 0f).finals().single()
        assertEquals(0.1f, piece.samples.first())
    }
}
