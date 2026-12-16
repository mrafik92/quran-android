@file:OptIn(ExperimentalForeignApi::class)

package io.github.mrafik92.quran

import io.github.mrafik92.quran.cinterop.recitation.RECITATION_LOG_WARN
import io.github.mrafik92.quran.cinterop.recitation.recitation_log_set
import io.github.mrafik92.quran.cinterop.recitation.recitation_recognizer_free
import io.github.mrafik92.quran.cinterop.recitation.recitation_recognizer_load
import io.github.mrafik92.quran.cinterop.recitation.recitation_recognizer_transcribe
import io.github.mrafik92.quran.cinterop.recitation.recitation_speech_detector_free
import io.github.mrafik92.quran.cinterop.recitation.recitation_speech_detector_load
import io.github.mrafik92.quran.cinterop.recitation.recitation_speech_detector_probability
import io.github.mrafik92.quran.cinterop.recitation.recitation_speech_detector_reset
import io.github.mrafik92.quran.cinterop.recitation.recitation_text_free
import cnames.structs.recitation_recognizer
import cnames.structs.recitation_speech_detector
import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.COpaquePointer
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.IntVar
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.readBytes
import kotlinx.cinterop.sizeOf
import kotlinx.cinterop.staticCFunction
import kotlinx.cinterop.toKString
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.value
import platform.Foundation.NSBundle
import platform.Foundation.NSProcessInfo
import platform.posix.fputs
import platform.posix.size_tVar
import platform.posix.stderr
import platform.darwin.sysctlbyname

/** The models' folder in the app's resources, where the Xcode build copies the Android app's assets. */
private const val ModelDirectory = "assets/recitation-local"
private const val RecognizerModel = "ggml-base-ar-quran-q8_0"
private const val DetectorModel = "ggml-silero-v6.2.0"

/** A model's path in [bundle], or null when the bundle lacks it. whisper.cpp reads it in place. */
private fun modelPath(bundle: NSBundle, name: String): String? =
    bundle.pathForResource(name, ofType = "bin", inDirectory = ModelDirectory)

/** Sends whisper.cpp's warnings and errors to the standard error, which Xcode's console shows. */
private val nativeLog = staticCFunction { level: Int, text: CPointer<ByteVar>?, _: COpaquePointer? ->
    if (level >= RECITATION_LOG_WARN && text != null) fputs(text.toKString(), stderr)
    Unit
}

/** Whether the sysctl [name], a CPU feature flag, is 1. A missing flag means the CPU lacks the feature. */
private fun cpuHas(name: String): Boolean = memScoped {
    val value = alloc<IntVar>()
    val size = alloc<size_tVar>().apply { this.value = sizeOf<IntVar>().toULong() }
    sysctlbyname(name, value.ptr, size.ptr, null, 0u) == 0 && value.value == 1
}

/**
 * On-device speech recognition with tarteel-ai/whisper-base-ar-quran, run through whisper.cpp's C interface in
 * `recitation_c.h`, which Android's JNI also calls. Audio never leaves the device. One instance must be used from
 * one thread at a time, and [close] frees the model's memory.
 */
class WhisperRecognizer private constructor(private var handle: CPointer<recitation_recognizer>?) : SpeechRecognizer {
    private val threads = NSProcessInfo.processInfo.activeProcessorCount.toInt().coerceIn(1, 4)

    override fun transcribe(audio: FloatArray, expected: List<String>, start: Int, finished: Boolean): List<HeardWord>? {
        val recognizer = checkNotNull(handle) { "Recognizer closed" }
        if (audio.isEmpty()) return emptyList()
        return memScoped {
            val length = alloc<size_tVar>()
            val text = audio.usePinned { samples ->
                recitation_recognizer_transcribe(
                    recognizer, samples.addressOf(0), audio.size, threads, expected.joinToString(" "), -1, start, finished, length.ptr
                )
            } ?: return null
            try {
                heardWords(text.readBytes(length.value.toInt()).decodeToString())
            } finally {
                recitation_text_free(text)
            }
        }
    }

    override fun close() {
        recitation_recognizer_free(handle)
        handle = null
    }

    companion object {
        /**
         * Whether this device can run the library. It uses the dot product and half precision instructions of
         * ARMv8.2, which every Apple silicon Mac and iPhone from the A13 on has, and which an older CPU would crash on.
         */
        val supported: Boolean by lazy { cpuHas("hw.optional.arm.FEAT_DotProd") && cpuHas("hw.optional.arm.FEAT_FP16") }

        /** Whether [bundle] carries the model, which local builds copy from `recitation-local/` to `assets/recitation-local/`. */
        fun hasModel(bundle: NSBundle = NSBundle.mainBundle): Boolean = modelPath(bundle, RecognizerModel) != null

        /** Loads the model at [path], which takes a second or two, or returns null when it can't. */
        fun load(path: String): WhisperRecognizer? {
            if (!supported) return null
            recitation_log_set(nativeLog, null)
            return recitation_recognizer_load(path)?.let(::WhisperRecognizer)
        }

        /** Loads the model from [bundle], or returns null when it is missing or fails to load. */
        fun load(bundle: NSBundle = NSBundle.mainBundle): WhisperRecognizer? = modelPath(bundle, RecognizerModel)?.let(::load)
    }
}

/** Silero speech detection through the C interface. Use from one thread, and [close] it to free its memory. */
class SileroDetector private constructor(private var handle: CPointer<recitation_speech_detector>?) : SpeechDetector {
    override fun probability(frame: FloatArray): Float? {
        if (frame.isEmpty()) return null
        return frame.usePinned { samples ->
            recitation_speech_detector_probability(handle, samples.addressOf(0), frame.size)
        }.takeIf { it >= 0f }
    }

    override fun reset() = recitation_speech_detector_reset(handle)

    override fun close() {
        recitation_speech_detector_free(handle)
        handle = null
    }

    companion object {
        /** Loads the detector at [path], or returns null when it can't, so loudness is used instead. */
        fun load(path: String): SileroDetector? {
            if (!WhisperRecognizer.supported) return null
            recitation_log_set(nativeLog, null)
            return recitation_speech_detector_load(path)?.let(::SileroDetector)
        }

        /** Loads the detector from [bundle], or returns null when it is missing or fails to load. */
        fun load(bundle: NSBundle = NSBundle.mainBundle): SileroDetector? = modelPath(bundle, DetectorModel)?.let(::load)
    }
}
