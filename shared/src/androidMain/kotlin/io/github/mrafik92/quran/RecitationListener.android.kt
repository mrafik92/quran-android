package io.github.mrafik92.quran

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.audiofx.NoiseSuppressor
import android.util.Log
import kotlinx.coroutines.CloseableCoroutineDispatcher
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asCoroutineDispatcher
import java.util.Locale
import java.util.concurrent.Executors

/** Records from the voice recognition source, with Android's noise suppressor where the device has it. */
private class AudioRecordMicrophone(private val record: AudioRecord) : Microphone {
    private var suppressor: NoiseSuppressor? = null

    override val dispatcher: CoroutineDispatcher get() = Dispatchers.IO

    override fun start(): Boolean {
        suppressor = if (NoiseSuppressor.isAvailable()) NoiseSuppressor.create(record.audioSessionId) else null
        suppressor?.enabled = true
        record.startRecording()
        return true
    }

    override suspend fun read(frame: FloatArray): Boolean {
        var read = 0
        while (read < frame.size) {
            val count = record.read(frame, read, frame.size - read, AudioRecord.READ_BLOCKING)
            if (count < 0) return false
            read += count
        }
        return true
    }

    override fun close() {
        try {
            record.stop()
        } catch (_: IllegalStateException) {
        }
        suppressor?.release()
        record.release()
    }
}

@SuppressLint("MissingPermission")
actual fun openMicrophone(): Microphone? {
    val frame = SpeechDetector.FrameSamples
    val bufferSize = maxOf(
        AudioRecord.getMinBufferSize(SpeechSampleRate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_FLOAT),
        frame * 4 * 16
    )
    val record = try {
        AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, SpeechSampleRate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_FLOAT, bufferSize)
    } catch (_: Exception) {
        null
    }
    if (record == null || record.state != AudioRecord.STATE_INITIALIZED) {
        record?.release()
        return null
    }
    return AudioRecordMicrophone(record)
}

internal actual fun recognitionDispatcher(): CloseableCoroutineDispatcher =
    Executors.newSingleThreadExecutor().asCoroutineDispatcher()

private const val Tag = "Recitation"

internal actual fun recitationLog(message: String, debug: Boolean) {
    if (debug) Log.d(Tag, message) else Log.i(Tag, message)
}

internal actual fun recitationDebugLogging(): Boolean = Log.isLoggable(Tag, Log.DEBUG)

internal actual fun formatDecimal(value: Float, digits: Int): String = "%.${digits}f".format(Locale.ROOT, value)
