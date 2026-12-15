@file:OptIn(ExperimentalForeignApi::class)

package io.github.mrafik92.quran

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.get
import kotlinx.cinterop.set
import platform.AVFAudio.AVAudioFormat
import platform.AVFAudio.AVAudioPCMBuffer
import platform.AVFAudio.AVAudioPCMFormatFloat32
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SpeechFrameConverterTest {
    /** A second of a 440 Hz tone at [rate] on [channels] channels, in buffers of [size] frames as a tap gives them. */
    private fun tone(rate: Double, channels: UInt, size: Int): List<AVAudioPCMBuffer> {
        val format = AVAudioFormat(AVAudioPCMFormatFloat32, rate, channels, false)
        val total = rate.toInt()
        return (0 until total step size).map { start ->
            val count = minOf(size, total - start)
            AVAudioPCMBuffer(format, count.toUInt()).apply {
                frameLength = count.toUInt()
                val data = floatChannelData!!
                for (channel in 0 until channels.toInt()) {
                    val samples = data[channel]!!
                    for (index in 0 until count) samples[index] = (0.5 * sin(2 * PI * 440 * (start + index) / rate)).toFloat()
                }
            }
        }
    }

    private fun check(rate: Double, channels: UInt) {
        val buffers = tone(rate, channels, 4800)
        val converter = assertNotNull(SpeechFrameConverter.from(buffers.first().format))
        val frames = buffers.flatMap { assertNotNull(converter.convert(it)) }
        assertTrue(frames.all { it.size == SpeechDetector.FrameSamples })
        // A second at 16 kHz, less what the resampler holds back.
        val expected = SpeechSampleRate / SpeechDetector.FrameSamples
        assertTrue(frames.size in expected - 1..expected, "${frames.size} frames from $rate Hz")
        val middle = frames[frames.size / 2]
        val rms = sqrt(middle.fold(0f) { sum, sample -> sum + sample * sample } / middle.size)
        assertTrue(abs(rms - 0.5f / sqrt(2f)) < 0.02f, "the tone keeps its level: $rms")
        // Past the resampler's start, the frames join into one smooth 440 Hz tone: no samples dropped, repeated or
        // reset at the tap's buffer boundaries. A 440 Hz sine of 0.5 moves at most 0.087 between 16 kHz samples.
        val stream = frames.drop(2).dropLast(1).flatMap { it.asList() }
        val steepest = stream.zipWithNext { a, b -> abs(b - a) }.max()
        assertTrue(steepest < 0.1f, "a step of $steepest breaks the tone")
        val crossings = stream.zipWithNext().count { (a, b) -> (a < 0f) != (b < 0f) }
        val expectedCrossings = 2 * 440 * stream.size / SpeechSampleRate.toFloat()
        assertTrue(abs(crossings - expectedCrossings) <= 2f, "$crossings zero crossings, not $expectedCrossings")
    }

    @Test
    fun resamplesTheMicrophoneToSixteenKilohertz() = check(48_000.0, 1u)

    @Test
    fun mixesStereoDownToMono() = check(44_100.0, 2u)

    @Test
    fun keepsSixteenKilohertzAsItIs() = check(16_000.0, 1u)

    @Test
    fun resamplesVoiceProcessingRates() = check(24_000.0, 2u)

    @Test
    fun noInputHasNoConverter() {
        assertNull(SpeechFrameConverter.from(AVAudioFormat(AVAudioPCMFormatFloat32, 0.0, 1u, false)))
    }
}
