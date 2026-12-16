@file:OptIn(ExperimentalForeignApi::class, BetaInteropApi::class, ExperimentalNativeApi::class)

package io.github.mrafik92.quran

import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.ObjCObjectVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.value
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import platform.AVFAudio.AVAudioFile
import platform.AVFAudio.AVAudioPCMBuffer
import platform.Foundation.NSError
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSOperationQueue
import platform.Foundation.NSURL
import platform.Foundation.NSUserDefaults
import platform.UIKit.UISceneDidEnterBackgroundNotification
import kotlin.experimental.ExperimentalNativeApi
import kotlin.native.Platform
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource

/**
 * Recitation from memory on iOS: the shared [RecitationListener] with whisper.cpp and Silero through cinterop, and
 * the microphone through AVAudioEngine. The models come from `assets/recitation-local/` in the bundle, which the
 * Xcode build copies from a checkout that has them, and without them practice leaves out the microphone.
 *
 * The microphone shares the audio session with the app's player, which keeps playing while the reciter listens
 * when [playing] says it is, so closing the microphone then leaves the session active.
 *
 * Listening ends when the app goes to the background, as on Android once the app is no longer visible. The shared
 * screens can't stop it themselves then, since Compose on iOS draws no frames in the background.
 */
fun iosRecitationRecognition(playing: () -> Boolean): RecitationRecognition {
    val recognition = ListenerRecognition(
        available = WhisperRecognizer.supported && WhisperRecognizer.hasModel(),
        loadRecognizer = { WhisperRecognizer.load() },
        loadDetector = { SileroDetector.load() },
        microphone = { debugClip()?.let(::ClipMicrophone) ?: openMicrophone(keepSessionActive = playing) }
    )
    NSNotificationCenter.defaultCenter.addObserverForName(UISceneDidEnterBackgroundNotification, null, NSOperationQueue.mainQueue) {
        recognition.end()
    }
    return recognition
}

/** The microphone permission, which iOS asks for with the explanation in the app's Info.plist. */
object IosMicrophoneAccess : MicrophoneAccess {
    override fun granted() = microphonePermitted()

    @Composable
    override fun rememberRequest(onResult: (granted: Boolean) -> Unit): () -> Unit {
        val scope = rememberCoroutineScope()
        return { scope.launch { onResult(requestMicrophonePermission()) } }
    }
}

/**
 * The recording a debug build plays in place of the microphone, from the launch argument
 * `-RecitationClip /path/to/clip.mp3`, so recitation can be checked in the simulator without a voice. Null in a
 * release build.
 */
private fun debugClip(): String? =
    if (Platform.isDebugBinary) NSUserDefaults.standardUserDefaults.stringForKey("RecitationClip")?.takeIf { it.isNotEmpty() } else null

/**
 * Plays the audio file at [path] as if it came from the microphone: converted to 16 kHz mono frames like the
 * microphone's, at the pace it was recorded, then silence, so the session ends as it does when the reciter stops.
 */
internal class ClipMicrophone(private val path: String) : Microphone {
    private var frames: List<FloatArray> = emptyList()
    private var next = 0
    private var started: TimeMark? = null

    override val dispatcher: CoroutineDispatcher get() = Dispatchers.Default

    override fun start(): Boolean {
        frames = readSpeechFrames(path) ?: run {
            recitationLog("can't read the clip $path")
            return false
        }
        recitationLog("playing $path in place of the microphone, ${frames.size * FrameMillis / 1000.0} s")
        started = TimeSource.Monotonic.markNow()
        return true
    }

    override suspend fun read(frame: FloatArray): Boolean {
        val start = started ?: return false
        val wait = (next * FrameMillis).milliseconds - start.elapsedNow()
        if (wait.isPositive()) delay(wait)
        if (next < frames.size) frames[next].copyInto(frame) else frame.fill(0f)
        next++
        return true
    }

    override fun close() {
        frames = emptyList()
        started = null
    }

    private companion object {
        /** How long one frame of [SpeechDetector.FrameSamples] samples lasts: 32 ms. */
        const val FrameMillis = SpeechDetector.FrameSamples * 1000L / SpeechSampleRate
    }
}

/** The audio file at [path] as 16 kHz mono frames of [SpeechDetector.FrameSamples] samples, or null. */
internal fun readSpeechFrames(path: String): List<FloatArray>? = memScoped {
    val error = alloc<ObjCObjectVar<NSError?>>()
    // An initializer that fails surfaces as an exception in Kotlin.
    val file = runCatching { AVAudioFile(forReading = NSURL.fileURLWithPath(path), error = error.ptr) }.getOrNull()
    val buffer = file?.let { runCatching { AVAudioPCMBuffer(it.processingFormat, it.length.toUInt()) }.getOrNull() }
    if (file == null || buffer == null || !file.readIntoBuffer(buffer, error.ptr)) {
        recitationLog("reading $path failed: ${error.value?.localizedDescription}")
        return null
    }
    SpeechFrameConverter.from(file.processingFormat)?.convert(buffer)
}
