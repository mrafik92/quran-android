package io.github.mrafik92.quran

import kotlinx.cinterop.ExperimentalForeignApi
import platform.AVFAudio.AVAudioSession
import platform.AVFAudio.AVAudioSessionCategoryPlayAndRecord
import platform.AVFAudio.AVAudioSessionCategoryPlayback
import platform.AVFAudio.AVAudioSessionInterruptionNotification
import platform.AVFAudio.AVAudioSessionInterruptionOptionKey
import platform.AVFAudio.AVAudioSessionInterruptionOptionShouldResume
import platform.AVFAudio.AVAudioSessionInterruptionTypeBegan
import platform.AVFAudio.AVAudioSessionInterruptionTypeEnded
import platform.AVFAudio.AVAudioSessionInterruptionTypeKey
import platform.AVFAudio.AVAudioSessionModeSpokenAudio
import platform.AVFAudio.AVAudioSessionRouteChangeNotification
import platform.AVFAudio.AVAudioSessionRouteChangeReasonKey
import platform.AVFAudio.AVAudioSessionRouteChangeReasonOldDeviceUnavailable
import platform.AVFAudio.AVAudioSessionSetActiveOptionNotifyOthersOnDeactivation
import platform.AVFAudio.setActive
import platform.Foundation.NSNotification
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSNumber
import platform.Foundation.NSOperationQueue

/**
 * The app's audio session while recitation plays: the playback category, so it keeps playing with the screen locked
 * and the silent switch on, in the spoken-audio mode, which lets navigation prompts pause it rather than talk over
 * it. Calls back on the main thread when a call or another app interrupts it, when the interruption ends, and when
 * headphones are unplugged, the counterpart of Android's audio focus and "becoming noisy" handling.
 */
internal class PlaybackSession(
    private val onInterrupted: () -> Unit,
    /** The interruption ended. [resume] is whether the system suggests playing again, as after a phone call. */
    private val onInterruptionEnded: (resume: Boolean) -> Unit,
    private val onHeadphonesUnplugged: () -> Unit
) {
    private val session get() = AVAudioSession.sharedInstance()
    private var active = false

    init {
        val center = NSNotificationCenter.defaultCenter
        center.addObserverForName(AVAudioSessionInterruptionNotification, session, NSOperationQueue.mainQueue) { note ->
            note?.let(::interruption)
        }
        center.addObserverForName(AVAudioSessionRouteChangeNotification, session, NSOperationQueue.mainQueue) { note ->
            if (note?.number(AVAudioSessionRouteChangeReasonKey) == AVAudioSessionRouteChangeReasonOldDeviceUnavailable) {
                onHeadphonesUnplugged()
            }
        }
    }

    private fun interruption(note: NSNotification) {
        when (note.number(AVAudioSessionInterruptionTypeKey)) {
            AVAudioSessionInterruptionTypeBegan -> {
                active = false
                onInterrupted()
            }
            AVAudioSessionInterruptionTypeEnded -> {
                val options = note.number(AVAudioSessionInterruptionOptionKey) ?: 0uL
                onInterruptionEnded(options and AVAudioSessionInterruptionOptionShouldResume != 0uL)
            }
        }
    }

    /**
     * Takes the audio for recitation. Sets the category each time, since listening from memory changes it, except
     * while the microphone is listening: its play-and-record category also plays, and the playback category would
     * cut off its input. The microphone puts the playback category back when it closes.
     */
    @OptIn(ExperimentalForeignApi::class)
    fun activate(): Boolean {
        if (session.category != AVAudioSessionCategoryPlayAndRecord) {
            session.setCategory(AVAudioSessionCategoryPlayback, mode = AVAudioSessionModeSpokenAudio, options = 0uL, error = null)
        }
        active = session.setActive(true, error = null)
        return active
    }

    /** Hands the audio back, so music another app paused can play again. */
    @OptIn(ExperimentalForeignApi::class)
    fun deactivate() {
        if (!active) return
        active = false
        session.setActive(false, withOptions = AVAudioSessionSetActiveOptionNotifyOthersOnDeactivation, error = null)
    }

    private fun NSNotification.number(key: String?): ULong? = (userInfo?.get(key) as? NSNumber)?.unsignedLongValue
}
