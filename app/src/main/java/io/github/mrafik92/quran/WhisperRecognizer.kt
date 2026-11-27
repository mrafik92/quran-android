package io.github.mrafik92.quran

import android.content.Context
import android.content.res.AssetManager
import android.os.Build
import java.io.File
import java.io.FileNotFoundException

/**
 * On-device speech recognition with tarteel-ai/whisper-base-ar-quran, run through whisper.cpp. Audio never
 * leaves the device. One instance must be used from one thread at a time.
 */
internal class WhisperRecognizer private constructor(private var handle: Long) : AutoCloseable {
    private val threads = Runtime.getRuntime().availableProcessors().coerceIn(1, 4)

    /**
     * Transcribes 16 kHz mono samples between -1 and 1, or returns null when recognition fails. Where the
     * recognizer is nearly undecided, it takes the word the [guide] expects, and such a word's confidence is low.
     * A [finished] piece of speech is heard more carefully than a preview, which takes about twice as long.
     */
    fun transcribe(samples: FloatArray, guide: RecitationGuide, finished: Boolean): List<HeardWord>? {
        check(handle != 0L) { "Recognizer closed" }
        val expected = guide.skeletons.joinToString(" ").toByteArray()
        val bytes = nativeTranscribe(handle, samples, threads, expected, guide.next, finished) ?: return null
        return String(bytes, Charsets.UTF_8).lineSequence().filter { it.isNotEmpty() }.mapNotNull { line ->
            val tab = line.lastIndexOf('\t')
            if (tab <= 0) null else HeardWord(line.substring(0, tab), line.substring(tab + 1).toFloatOrNull() ?: 0f)
        }.toList()
    }

    override fun close() {
        if (handle != 0L) nativeFree(handle)
        handle = 0L
    }

    companion object {
        /** The 8-bit model, kept with the other local-only assets out of git. */
        private const val ModelAsset = "recitation-local/ggml-base-ar-quran-q8_0.bin"

        fun hasModel(assets: AssetManager) = try {
            assets.openFd(ModelAsset).close()
            true
        } catch (_: FileNotFoundException) {
            false
        }

        /**
         * Whether this device can run the native library. The arm64 build uses the dot product and half precision
         * instructions of ARMv8.2, so older ARM CPUs would crash on them.
         */
        val supported: Boolean by lazy {
            when (Build.SUPPORTED_ABIS.firstOrNull()) {
                "x86_64" -> true
                "arm64-v8a" -> try {
                    val features = File("/proc/cpuinfo").readLines().filter { it.startsWith("Features") }
                    features.isNotEmpty() && features.all { "asimddp" in it && "fphp" in it }
                } catch (_: Exception) {
                    false
                }
                else -> false
            }
        }

        /**
         * Copies the model out of the APK on first use, since whisper.cpp reads it from a file, then loads it.
         * Takes a second or two. Returns null when the model is missing or fails to load.
         */
        fun load(context: Context): WhisperRecognizer? {
            if (!supported) return null
            val model = modelFile(context, ModelAsset) ?: return null
            System.loadLibrary("quranrecitation")
            val handle = nativeLoad(model.path)
            return if (handle == 0L) null else WhisperRecognizer(handle)
        }

        @JvmStatic private external fun nativeLoad(path: String): Long
        @JvmStatic private external fun nativeFree(handle: Long)
        @JvmStatic private external fun nativeTranscribe(handle: Long, audio: FloatArray, threads: Int, expected: ByteArray, next: Int, finished: Boolean): ByteArray?
    }
}

/** Copies a model out of the APK into app storage on first use, or returns null when the APK lacks it. */
internal fun modelFile(context: Context, asset: String): File? {
    val model = File(context.noBackupFilesDir, asset.substringAfterLast('/'))
    val size = try {
        context.assets.openFd(asset).use { it.length }
    } catch (_: FileNotFoundException) {
        return null
    }
    if (model.length() != size) {
        val partial = File(model.path + ".part")
        context.assets.open(asset).use { input -> partial.outputStream().use { input.copyTo(it, 1 shl 20) } }
        check(partial.renameTo(model)) { "Could not save $asset" }
    }
    return model
}

/**
 * Silero voice activity detection (MIT), which tells speech from background noise far better than loudness
 * does. It reads 512-sample frames in order and keeps its state between them. Use from one thread.
 */
internal class SpeechDetector private constructor(private var handle: Long) : AutoCloseable {
    /** The probability that [frame], the next 512 samples, is speech, or null when detection fails. */
    fun speech(frame: FloatArray): Float? = nativeProbability(handle, frame).takeIf { it >= 0f }

    fun reset() = nativeReset(handle)

    override fun close() {
        if (handle != 0L) nativeFree(handle)
        handle = 0L
    }

    companion object {
        const val FrameSamples = 512
        private const val ModelAsset = "recitation-local/ggml-silero-v6.2.0.bin"

        /** Loads the detector, or returns null when it is missing, so loudness is used instead. */
        fun load(context: Context): SpeechDetector? {
            if (!WhisperRecognizer.supported) return null
            val model = modelFile(context, ModelAsset) ?: return null
            System.loadLibrary("quranrecitation")
            val handle = nativeLoad(model.path)
            return if (handle == 0L) null else SpeechDetector(handle)
        }

        @JvmStatic private external fun nativeLoad(path: String): Long
        @JvmStatic private external fun nativeFree(handle: Long)
        @JvmStatic private external fun nativeReset(handle: Long)
        @JvmStatic private external fun nativeProbability(handle: Long, audio: FloatArray): Float
    }
}
