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
internal class WhisperRecognizer private constructor(private var handle: Long) : SpeechRecognizer {
    private val threads = Runtime.getRuntime().availableProcessors().coerceIn(1, 4)

    override fun transcribe(audio: FloatArray, expected: List<String>, start: Int, finished: Boolean): List<HeardWord>? {
        check(handle != 0L) { "Recognizer closed" }
        val skeletons = expected.joinToString(" ").toByteArray()
        val bytes = nativeTranscribe(handle, audio, threads, skeletons, start, finished) ?: return null
        return heardWords(String(bytes, Charsets.UTF_8))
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

/** Silero speech detection through the JNI, which [SpeechDetector.Companion.load] loads. */
internal class SileroDetector private constructor(private var handle: Long) : SpeechDetector {
    override fun probability(frame: FloatArray): Float? = nativeProbability(handle, frame).takeIf { it >= 0f }

    override fun reset() = nativeReset(handle)

    override fun close() {
        if (handle != 0L) nativeFree(handle)
        handle = 0L
    }

    companion object {
        private const val ModelAsset = "recitation-local/ggml-silero-v6.2.0.bin"

        fun load(context: Context): SileroDetector? {
            if (!WhisperRecognizer.supported) return null
            val model = modelFile(context, ModelAsset) ?: return null
            System.loadLibrary("quranrecitation")
            val handle = nativeLoad(model.path)
            return if (handle == 0L) null else SileroDetector(handle)
        }

        @JvmStatic private external fun nativeLoad(path: String): Long
        @JvmStatic private external fun nativeFree(handle: Long)
        @JvmStatic private external fun nativeReset(handle: Long)
        @JvmStatic private external fun nativeProbability(handle: Long, audio: FloatArray): Float
    }
}

/** Loads the speech detector, or returns null when it is missing, so loudness is used instead. */
internal fun SpeechDetector.Companion.load(context: Context): SpeechDetector? = SileroDetector.load(context)
