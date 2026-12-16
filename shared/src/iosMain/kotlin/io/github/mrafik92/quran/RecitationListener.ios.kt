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
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.concurrent.Volatile
import platform.AVFAudio.AVAudioApplication
import platform.AVFAudio.AVAudioApplicationRecordPermissionGranted
import platform.AVFAudio.AVAudioConverter
import platform.AVFAudio.AVAudioConverterInputStatus_HaveData
import platform.AVFAudio.AVAudioConverterInputStatus_NoDataNow
import platform.AVFAudio.AVAudioConverterOutputStatus_Error
import platform.AVFAudio.AVAudioConverterOutputStatus_HaveData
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
import platform.AVFAudio.AVAudioSessionMediaServicesWereResetNotification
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
 * Converts the microphone's audio to 16 kHz mono frames of [SpeechDetector.FrameSamples] samples, keeping the
 * samples short of a whole frame for the next buffer. Use from one thread.
 */
internal class SpeechFrameConverter private constructor(private val converter: AVAudioConverter, private val target: AVAudioFormat) {
    private var pending = FloatArray(SpeechDetector.FrameSamples)
    private var pendingCount = 0

    /** The whole frames [buffer] completes, or null when conversion fails. */
    fun convert(buffer: AVAudioPCMBuffer): List<FloatArray>? {
        val capacity = ceil(buffer.frameLength.toDouble() * target.sampleRate / buffer.format.sampleRate).toUInt() + 32u
        val frames = mutableListOf<FloatArray>()
        var supplied = false
        do {
            val output = AVAudioPCMBuffer(target, capacity)
            val status = memScoped {
                val error = alloc<ObjCObjectVar<NSError?>>()
                converter.convertToBuffer(output, error.ptr) { _, inputStatus ->
                    if (supplied) {
                        // More will come with the next buffer, so the converter keeps its state rather than ending.
                        inputStatus?.pointed?.value = AVAudioConverterInputStatus_NoDataNow
                        null
                    } else {
                        supplied = true
                        inputStatus?.pointed?.value = AVAudioConverterInputStatus_HaveData
                        buffer
                    }
                }
            }
            if (status == AVAudioConverterOutputStatus_Error) return null
            val samples = output.floatChannelData?.get(0) ?: return frames
            for (index in 0 until output.frameLength.toInt()) {
                pending[pendingCount++] = samples[index]
                if (pendingCount == pending.size) {
                    frames += pending
                    pending = FloatArray(SpeechDetector.FrameSamples)
                    pendingCount = 0
                }
            }
            // A full output buffer may leave converted audio behind, which the next call collects.
        } while (status == AVAudioConverterOutputStatus_HaveData)
        return frames
    }

    companion object {
        /** A converter from [input], or null when the input has no audio, as when there is no microphone. */
        fun from(input: AVAudioFormat): SpeechFrameConverter? {
            if (input.sampleRate <= 0.0 || input.channelCount == 0u) return null
            val target = AVAudioFormat(AVAudioPCMFormatFloat32, SpeechSampleRate.toDouble(), 1u, false)
            val converter = AVAudioConverter(input, target) ?: return null
            converter.downmix = true
            return SpeechFrameConverter(converter, target)
        }
    }
}

/**
 * Records with AVAudioEngine, with the input's voice processing on for noise suppression where the device offers
 * it, and converts the audio to 16 kHz mono frames of [SpeechDetector.FrameSamples] samples. The audio session
 * plays and records, so recitation audio keeps playing through the speaker. An interruption, such as a call, or a
 * change of audio route ends the recording as a failure.
 *
 * Closing puts back the session's category, mode and options as they were, unless something else changed them
 * meanwhile, and deactivates the session unless [keepSessionActive], as while the app's player is playing:
 * deactivating would stop it.
 */
private class AudioEngineMicrophone(private val keepSessionActive: () -> Boolean) : Microphone {
    private val engine = AVAudioEngine()
    private val frames = Channel<FloatArray>(Channel.UNLIMITED)
    private val observers = mutableListOf<NSObjectProtocol>()
    private var tapped = false

    /** Whether this microphone activated the audio session, so [close] leaves alone one it never took. */
    private var activated = false

    /** The session's category, mode and options before [start] changed them, which [close] puts back. */
    private var previous: Triple<String?, String?, ULong>? = null

    /** Set once the engine runs, so a configuration change from turning on voice processing before that is ignored. */
    @Volatile
    private var recording = false

    // The audio arrives on the engine's own thread and waits in the channel, so the reads need no thread of their own.
    override val dispatcher: CoroutineDispatcher get() = Dispatchers.Default

    override fun start(): Boolean = memScoped {
        val error = alloc<ObjCObjectVar<NSError?>>()
        val session = AVAudioSession.sharedInstance()
        val options = AVAudioSessionCategoryOptionDefaultToSpeaker or AVAudioSessionCategoryOptionAllowBluetooth
        previous = Triple(session.category, session.mode, session.categoryOptions)
        if (!session.setCategory(AVAudioSessionCategoryPlayAndRecord, AVAudioSessionModeDefault, options, error.ptr) ||
            !session.setActive(true, error.ptr)
        ) {
            recitationLog("the audio session failed: ${error.value?.localizedDescription}")
            return false
        }
        activated = true
        val input = engine.inputNode
        // Noise suppression and echo cancellation, as Android's NoiseSuppressor. The simulator may lack it.
        if (!input.setVoiceProcessingEnabled(true, error.ptr)) {
            recitationLog("no voice processing: ${error.value?.localizedDescription}")
        }
        val format = input.outputFormatForBus(0u)
        val converter = SpeechFrameConverter.from(format)
        if (converter == null) {
            // As when the app may not record: the input then has no channels and no sample rate.
            recitationLog("the microphone gives no audio: $format")
            return false
        }
        // The tap runs on the engine's thread, one buffer at a time.
        input.installTapOnBus(0u, 4096u, format) { buffer, _ ->
            val converted = buffer?.let(converter::convert)
            if (converted == null) frames.close() else converted.forEach { frames.trySend(it) }
        }
        tapped = true
        val center = NSNotificationCenter.defaultCenter
        observers += center.addObserverForName(AVAudioSessionInterruptionNotification, session, null) { frames.close() }
        observers += center.addObserverForName(AVAudioSessionMediaServicesWereResetNotification, session, null) { frames.close() }
        // A new input or output route stops the engine, which then posts this.
        observers += center.addObserverForName(AVAudioEngineConfigurationChangeNotification, engine, null) {
            if (recording && !engine.running) frames.close()
        }
        engine.prepare()
        if (!engine.startAndReturnError(error.ptr)) {
            recitationLog("the microphone failed: ${error.value?.localizedDescription}")
            return false
        }
        recording = true
        true
    }

    override suspend fun read(frame: FloatArray): Boolean {
        // The tap brings audio about ten times a second, so a long wait means the engine stopped without a word.
        val received = withTimeoutOrNull(StalledMillis) { frames.receiveCatching() }
        if (received == null) recitationLog("the microphone stopped sending audio")
        val next = received?.getOrNull() ?: return false
        next.copyInto(frame)
        return true
    }

    override fun close() {
        recording = false
        observers.forEach(NSNotificationCenter.defaultCenter::removeObserver)
        observers.clear()
        if (tapped) engine.inputNode.removeTapOnBus(0u)
        tapped = false
        engine.stop()
        frames.close()
        val session = AVAudioSession.sharedInstance()
        // Deactivating stops any audio the app is playing, so only a session this microphone activated is let go,
        // and not while the app's player is using it.
        if (activated && !keepSessionActive()) session.setActive(false, AVAudioSessionSetActiveOptionNotifyOthersOnDeactivation, null)
        activated = false
        // As the player left it, say: the playback category keeps recitation playing in the background and with the
        // silent switch on. A category someone set since, as the player does when it starts, stays.
        previous?.let { (category, mode, options) ->
            if (category != null && mode != null && session.category == AVAudioSessionCategoryPlayAndRecord) {
                session.setCategory(category, mode, options, null)
            }
        }
        previous = null
    }
}

/** How long the microphone may go without audio before the session ends as a failure. */
private const val StalledMillis = 3_000L

actual fun openMicrophone(): Microphone? = AudioEngineMicrophone(keepSessionActive = { false })

/** The microphone, leaving the audio session active when it closes while [keepSessionActive] holds. */
internal fun openMicrophone(keepSessionActive: () -> Boolean): Microphone = AudioEngineMicrophone(keepSessionActive)

@OptIn(DelicateCoroutinesApi::class, ExperimentalCoroutinesApi::class)
internal actual fun recognitionDispatcher(): CloseableCoroutineDispatcher = newSingleThreadContext("Recitation")

// NSLog reaches Xcode's console and the device's log. The message goes in the format, with its percent signs
// escaped: a Kotlin string passed for %@ crashed the simulator.
internal actual fun recitationLog(message: String, debug: Boolean) {
    NSLog("Recitation: " + message.replace("%", "%%"))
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
