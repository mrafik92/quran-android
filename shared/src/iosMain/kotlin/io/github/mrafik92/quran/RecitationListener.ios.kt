@file:OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)

package io.github.mrafik92.quran

import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.ObjCObjectVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.get
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.pointed
import kotlinx.cinterop.ptr
import kotlinx.cinterop.value
import kotlinx.coroutines.CloseableCoroutineDispatcher
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.DelicateCoroutinesApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.newSingleThreadContext
import kotlinx.coroutines.suspendCancellableCoroutine
import platform.AVFAudio.AVAudioApplication
import platform.AVFAudio.AVAudioApplicationRecordPermissionGranted
import platform.AVFAudio.AVAudioConverter
import platform.AVFAudio.AVAudioConverterInputStatus_HaveData
import platform.AVFAudio.AVAudioConverterInputStatus_NoDataNow
import platform.AVFAudio.AVAudioConverterOutputStatus_Error
import platform.AVFAudio.AVAudioEngine
import platform.AVFAudio.AVAudioEngineConfigurationChangeNotification
import platform.AVFAudio.AVAudioFormat
import platform.AVFAudio.AVAudioPCMBuffer
import platform.AVFAudio.AVAudioPCMFormatFloat32
import platform.AVFAudio.AVAudioSession
import platform.AVFAudio.AVAudioSessionCategoryOptionAllowBluetooth
import platform.AVFAudio.AVAudioSessionCategoryOptionDefaultToSpeaker
import platform.AVFAudio.AVAudioSessionCategoryPlayAndRecord
import platform.AVFAudio.AVAudioSessionInterruptionNotification
import platform.AVFAudio.AVAudioSessionModeDefault
import platform.AVFAudio.AVAudioSessionRecordPermissionGranted
import platform.AVFAudio.AVAudioSessionSetActiveOptionNotifyOthersOnDeactivation
import platform.AVFAudio.setActive
import platform.Foundation.NSError
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSOperatingSystemVersion
import platform.Foundation.NSProcessInfo
import platform.darwin.NSObjectProtocol
import kotlinx.cinterop.cValue
import kotlin.coroutines.resume
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import platform.Foundation.NSLog
import platform.Foundation.NSUserDefaults

/** iOS 17 replaced AVAudioSession's record permission with AVAudioApplication's. */
private val hasAudioApplication: Boolean by lazy {
    NSProcessInfo.processInfo.isOperatingSystemAtLeastVersion(cValue<NSOperatingSystemVersion> { majorVersion = 17 })
}

/** Whether the user has let the app record from the microphone. */
@Suppress("DEPRECATION")
fun microphonePermitted(): Boolean =
    if (hasAudioApplication) {
        AVAudioApplication.sharedInstance.recordPermission == AVAudioApplicationRecordPermissionGranted
    } else {
        AVAudioSession.sharedInstance().recordPermission == AVAudioSessionRecordPermissionGranted
    }

/**
 * Asks the user to let the app record, the first time, and returns whether they have. The app's Info.plist must
 * carry NSMicrophoneUsageDescription, or iOS ends the app.
 */
@Suppress("DEPRECATION")
suspend fun requestMicrophonePermission(): Boolean = suspendCancellableCoroutine { continuation ->
    val answer = { granted: Boolean -> if (continuation.isActive) continuation.resume(granted) }
    if (hasAudioApplication) {
        AVAudioApplication.requestRecordPermissionWithCompletionHandler(answer)
    } else {
        AVAudioSession.sharedInstance().requestRecordPermission(answer)
    }
}

/**
 * Records with AVAudioEngine, with the input's voice processing on for noise suppression where the device offers
 * it, and converts the audio to 16 kHz mono frames of [SpeechDetector.FrameSamples] samples. The audio session
 * plays and records, so recitation audio keeps playing through the speaker. An interruption, such as a call, or a
 * change of audio route ends the recording as a failure.
 */
private class AudioEngineMicrophone : Microphone {
    private val engine = AVAudioEngine()
    private val frames = Channel<FloatArray>(Channel.UNLIMITED)
    private val observers = mutableListOf<NSObjectProtocol>()
    private var pending = FloatArray(SpeechDetector.FrameSamples)
    private var pendingCount = 0
    private var tapped = false

    // The audio arrives on the engine's own thread and waits in the channel, so the reads need no thread of their own.
    override val dispatcher: CoroutineDispatcher get() = Dispatchers.Default

    override fun start(): Boolean = memScoped {
        val error = alloc<ObjCObjectVar<NSError?>>()
        val session = AVAudioSession.sharedInstance()
        val options = AVAudioSessionCategoryOptionDefaultToSpeaker or AVAudioSessionCategoryOptionAllowBluetooth
        if (!session.setCategory(AVAudioSessionCategoryPlayAndRecord, AVAudioSessionModeDefault, options, error.ptr) ||
            !session.setActive(true, error.ptr)
        ) {
            NSLog("Recitation: the audio session failed: %@", error.value?.localizedDescription)
            return false
        }
        val input = engine.inputNode
        // Noise suppression and echo cancellation, as Android's NoiseSuppressor. The simulator may lack it.
        if (!input.setVoiceProcessingEnabled(true, error.ptr)) {
            NSLog("Recitation: no voice processing: %@", error.value?.localizedDescription)
        }
        val format = input.outputFormatForBus(0u)
        val target = AVAudioFormat(AVAudioPCMFormatFloat32, SpeechSampleRate.toDouble(), 1u, false)
        if (format.sampleRate <= 0.0 || format.channelCount == 0u) return false
        val converter = AVAudioConverter(format, target).apply { downmix = true }
        input.installTapOnBus(0u, 4096u, format) { buffer, _ -> if (buffer != null) convert(buffer, converter, target) }
        tapped = true
        val center = NSNotificationCenter.defaultCenter
        observers += center.addObserverForName(AVAudioSessionInterruptionNotification, session, null) { frames.close() }
        observers += center.addObserverForName(AVAudioEngineConfigurationChangeNotification, engine, null) { frames.close() }
        engine.prepare()
        if (!engine.startAndReturnError(error.ptr)) {
            NSLog("Recitation: the microphone failed: %@", error.value?.localizedDescription)
            return false
        }
        true
    }

    /** Converts a buffer from the microphone and queues its whole frames. Runs on the engine's thread. */
    private fun convert(buffer: AVAudioPCMBuffer, converter: AVAudioConverter, target: AVAudioFormat) {
        val capacity = ceil(buffer.frameLength.toDouble() * target.sampleRate / buffer.format.sampleRate).toUInt() + 32u
        val output = AVAudioPCMBuffer(target, capacity)
        var supplied = false
        val status = memScoped {
            val error = alloc<ObjCObjectVar<NSError?>>()
            converter.convertToBuffer(output, error.ptr) { _, inputStatus ->
                if (supplied) {
                    inputStatus?.pointed?.value = AVAudioConverterInputStatus_NoDataNow
                    null
                } else {
                    supplied = true
                    inputStatus?.pointed?.value = AVAudioConverterInputStatus_HaveData
                    buffer
                }
            }
        }
        if (status == AVAudioConverterOutputStatus_Error) {
            frames.close()
            return
        }
        val samples = output.floatChannelData?.get(0) ?: return
        for (index in 0 until output.frameLength.toInt()) {
            pending[pendingCount++] = samples[index]
            if (pendingCount == pending.size) {
                frames.trySend(pending)
                pending = FloatArray(SpeechDetector.FrameSamples)
                pendingCount = 0
            }
        }
    }

    override suspend fun read(frame: FloatArray): Boolean {
        val next = frames.receiveCatching().getOrNull() ?: return false
        next.copyInto(frame)
        return true
    }

    override fun close() {
        observers.forEach(NSNotificationCenter.defaultCenter::removeObserver)
        observers.clear()
        if (tapped) engine.inputNode.removeTapOnBus(0u)
        tapped = false
        engine.stop()
        frames.close()
        AVAudioSession.sharedInstance().setActive(false, AVAudioSessionSetActiveOptionNotifyOthersOnDeactivation, null)
    }
}

actual fun openMicrophone(): Microphone? = AudioEngineMicrophone()

@OptIn(DelicateCoroutinesApi::class, ExperimentalCoroutinesApi::class)
internal actual fun recognitionDispatcher(): CloseableCoroutineDispatcher = newSingleThreadContext("Recitation")

internal actual fun recitationLog(message: String, debug: Boolean) {
    NSLog("Recitation: %@", message)
}

/** Debug lines, which `-RecitationDebug YES` in the scheme's launch arguments turns on. */
internal actual fun recitationDebugLogging(): Boolean = NSUserDefaults.standardUserDefaults.boolForKey("RecitationDebug")

/** Rounds half away from zero, as Java's formatter does. */
internal actual fun formatDecimal(value: Float, digits: Int): String {
    var scale = 1L
    repeat(digits) { scale *= 10 }
    val scaled = floor(abs(value.toDouble()) * scale + 0.5).toLong()
    val whole = scaled / scale
    val fraction = (scaled % scale).toString().padStart(digits, '0')
    val sign = if (value < 0 && scaled != 0L) "-" else ""
    return if (digits == 0) "$sign$whole" else "$sign$whole.$fraction"
}
