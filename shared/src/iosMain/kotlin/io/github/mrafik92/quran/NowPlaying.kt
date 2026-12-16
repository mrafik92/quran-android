package io.github.mrafik92.quran

import platform.MediaPlayer.MPChangePlaybackPositionCommandEvent
import platform.MediaPlayer.MPMediaItemPropertyAlbumTitle
import platform.MediaPlayer.MPMediaItemPropertyArtist
import platform.MediaPlayer.MPMediaItemPropertyPlaybackDuration
import platform.MediaPlayer.MPMediaItemPropertyTitle
import platform.MediaPlayer.MPNowPlayingInfoCenter
import platform.MediaPlayer.MPNowPlayingInfoMediaTypeAudio
import platform.MediaPlayer.MPNowPlayingInfoPropertyDefaultPlaybackRate
import platform.MediaPlayer.MPNowPlayingInfoPropertyElapsedPlaybackTime
import platform.MediaPlayer.MPNowPlayingInfoPropertyMediaType
import platform.MediaPlayer.MPNowPlayingInfoPropertyPlaybackQueueCount
import platform.MediaPlayer.MPNowPlayingInfoPropertyPlaybackQueueIndex
import platform.MediaPlayer.MPNowPlayingInfoPropertyPlaybackRate
import platform.MediaPlayer.MPRemoteCommand
import platform.MediaPlayer.MPRemoteCommandCenter
import platform.MediaPlayer.MPRemoteCommandEvent
import platform.MediaPlayer.MPRemoteCommandHandlerStatusCommandFailed
import platform.MediaPlayer.MPRemoteCommandHandlerStatusNoActionableNowPlayingItem
import platform.MediaPlayer.MPRemoteCommandHandlerStatusSuccess
import platform.Foundation.NSNumber

/** What the lock screen and Control Center show for the ayah being recited. */
internal data class NowPlayingItem(
    /** The surah and ayah, as the player bar titles it. */
    val title: String,
    val reciter: String,
    val surah: String,
    val index: Int,
    val count: Int,
    /** Seconds, or null before the file's length is known. */
    val duration: Double?,
    val elapsed: Double,
    /** The rate playing now, 0 while paused or waiting. */
    val rate: Float,
    val speed: Float
)

/** The commands the lock screen, Control Center, headphones and a car send to the player. */
internal interface RemoteControls {
    /** Whether there is a queue for the commands to act on. */
    val hasQueue: Boolean
    fun play()
    fun pause()
    fun toggle()
    fun next()
    fun previous()
    fun seek(seconds: Double)
}

/**
 * The system's media controls for recitation, as Android's media session gives them: the title, reciter, position
 * and rate in [MPNowPlayingInfoCenter], and play, pause, next, previous and scrubbing through [MPRemoteCommandCenter].
 */
internal class NowPlaying(private val controls: RemoteControls) {
    private val commands = MPRemoteCommandCenter.sharedCommandCenter()

    init {
        commands.playCommand.handle { controls.play() }
        commands.pauseCommand.handle { controls.pause() }
        commands.togglePlayPauseCommand.handle { controls.toggle() }
        commands.nextTrackCommand.handle { controls.next() }
        commands.previousTrackCommand.handle { controls.previous() }
        commands.changePlaybackPositionCommand.addTargetWithHandler { event ->
            val position = (event as? MPChangePlaybackPositionCommandEvent)?.positionTime
            when {
                !controls.hasQueue -> MPRemoteCommandHandlerStatusNoActionableNowPlayingItem
                position == null -> MPRemoteCommandHandlerStatusCommandFailed
                else -> {
                    controls.seek(position)
                    MPRemoteCommandHandlerStatusSuccess
                }
            }
        }
        // Speed has its own menu in the app, and skipping by seconds means little in a single ayah.
        listOf(
            commands.skipForwardCommand, commands.skipBackwardCommand, commands.seekForwardCommand,
            commands.seekBackwardCommand, commands.changePlaybackRateCommand
        ).forEach { it.enabled = false }
    }

    private fun MPRemoteCommand.handle(action: () -> Unit) {
        addTargetWithHandler { _: MPRemoteCommandEvent? ->
            if (controls.hasQueue) {
                action()
                MPRemoteCommandHandlerStatusSuccess
            } else {
                MPRemoteCommandHandlerStatusNoActionableNowPlayingItem
            }
        }
    }

    fun show(item: NowPlayingItem, hasPrevious: Boolean, hasNext: Boolean) {
        commands.previousTrackCommand.enabled = hasPrevious
        commands.nextTrackCommand.enabled = hasNext
        commands.changePlaybackPositionCommand.enabled = item.duration != null
        val info = mutableMapOf<Any?, Any?>(
            MPMediaItemPropertyTitle to item.title,
            MPMediaItemPropertyArtist to item.reciter,
            MPMediaItemPropertyAlbumTitle to item.surah,
            MPNowPlayingInfoPropertyMediaType to NSNumber(unsignedLong = MPNowPlayingInfoMediaTypeAudio),
            MPNowPlayingInfoPropertyPlaybackQueueIndex to NSNumber(unsignedLong = item.index.toULong()),
            MPNowPlayingInfoPropertyPlaybackQueueCount to NSNumber(unsignedLong = item.count.toULong()),
            MPNowPlayingInfoPropertyElapsedPlaybackTime to NSNumber(double = item.elapsed),
            MPNowPlayingInfoPropertyPlaybackRate to NSNumber(float = item.rate),
            MPNowPlayingInfoPropertyDefaultPlaybackRate to NSNumber(float = item.speed)
        )
        item.duration?.let { info[MPMediaItemPropertyPlaybackDuration] = NSNumber(double = it) }
        MPNowPlayingInfoCenter.defaultCenter().nowPlayingInfo = info
    }

    fun clear() {
        MPNowPlayingInfoCenter.defaultCenter().nowPlayingInfo = null
        commands.previousTrackCommand.enabled = false
        commands.nextTrackCommand.enabled = false
        commands.changePlaybackPositionCommand.enabled = false
    }
}
