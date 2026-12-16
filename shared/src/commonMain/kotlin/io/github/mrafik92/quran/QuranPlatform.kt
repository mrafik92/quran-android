package io.github.mrafik92.quran

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.StateFlow
import okio.Path
import org.jetbrains.compose.resources.StringResource

/**
 * What the shared screens need from the platform they run on. The Android app implements it with its media
 * session, download service, recognizer and system services, and the screens reach it through
 * [LocalQuranPlatform]. Opening links and haptics need nothing here: Compose's `LocalUriHandler` and
 * `LocalHapticFeedback` work on every platform.
 */
interface QuranPlatform {
    /** The bundled files: the Tanzil text and, in a local build, the Madani layout, page fonts and models. */
    val assets: AppAssets

    /** Turns the page font files in [assets] into Compose fonts. */
    val pageFonts: PageFonts

    val player: RecitationPlayer
    val downloads: Downloads
    val recognition: RecitationRecognition
    val microphone: MicrophoneAccess

    /** The app's private files, kept until the app is removed, such as recitation's mistake log. */
    val filesDirectory: Path

    /** Whether the device has a connection that reaches the internet. */
    fun online(): Boolean

    /** Whether the connection is metered, such as mobile data, where large downloads ask first. */
    fun onMeteredNetwork(): Boolean

    /** The space left where downloads are kept, in bytes. Blocks, so call it off the main thread. */
    fun freeBytes(): Long

    /** [bytes] in the platform's short form for file sizes, in Arabic. */
    fun formatBytes(bytes: Long): String

    /** [fraction], between 0 and 1, as an Arabic percentage. */
    fun formatPercent(fraction: Float): String

    /** Whether a screen reader that explores by touch, TalkBack or VoiceOver, is on. */
    fun isScreenReaderOn(): Boolean

    /** Speaks [message] through the screen reader, if one is on, without moving its focus. */
    fun announce(message: String)

    /** Shows [message] briefly without interrupting reading, as a toast does on Android. */
    fun showMessage(message: String)

    /** Keeps the screen from sleeping while [on], such as while recitation plays. */
    fun keepScreenOn(on: Boolean)

    /** Hides the status and navigation bars while [hidden], as the full-screen ayah reader does. A swipe shows them. */
    fun hideSystemBars(hidden: Boolean)

    /** Writes [message] to the platform's log for recitation, when its debug logging is on. */
    fun logRecitation(message: () -> String)
}

val LocalQuranPlatform = staticCompositionLocalOf<QuranPlatform> { error("No QuranPlatform provided") }

/** Why recitation can't play, as the player bar shows it. Only a failed ayah can be tried again. */
enum class PlayerError(val message: StringResource, val retryable: Boolean) {
    ConnectFailed(Res.string.audio_connect_failed, retryable = false),
    PlayerUnavailable(Res.string.audio_player_unavailable, retryable = false),
    PlaybackFailed(Res.string.audio_unavailable, retryable = true)
}

/** What the recitation player is doing, for the player bar and the page that follows the reciter. */
data class PlayerState(
    val playing: Boolean = false,
    /** Whether the player is preparing, buffering or playing, rather than stopped, ended or failed. */
    val active: Boolean = false,
    val repeating: Boolean = false,
    val hasPreviousAyah: Boolean = false,
    val hasNextAyah: Boolean = false,
    /** The queue's title, the surah and ayah being recited. */
    val title: String? = null,
    /** The reciter actually playing, which can differ from the one now selected. */
    val reciter: Reciter? = null,
    /** The ayat of the queue, within its surah. */
    val range: IntRange? = null,
    /** The ayah being recited, while the player is active. */
    val recitingAyah: VerseKey? = null,
    val speed: Float = 1f,
    val error: PlayerError? = null
)

/** Recitation playback, which keeps playing in the background and from the lock screen. */
interface RecitationPlayer {
    val state: StateFlow<PlayerState>

    /** Plays [range] of [surah] with [reciter], looping over it when [repeat]. */
    fun play(reciter: Reciter, surah: Surah, range: IntRange, repeat: Boolean)

    fun pause()
    fun resume()
    fun previousAyah()
    fun nextAyah()

    /** Ends recitation, clears the queue and the loop, and dismisses an error. */
    fun stop()

    /** Plays the queue again with [reciter], from the start of the ayah being recited, keeping range and loop. */
    fun switchReciter(reciter: Reciter)

    /** Sets the speed without changing the pitch. */
    fun setSpeed(speed: Float)

    /** Tries a failed queue again from where it failed. */
    fun retry()
}

/**
 * Downloads for offline use: the queue the Downloads screen and the platform's background download share, and
 * the files on the device.
 */
interface Downloads {
    val state: StateFlow<DownloadsState>

    /** The downloaded and automatically saved files. */
    val store: OfflineStore

    /** Ayat played online are kept up to this many bytes, the least recently played going first. */
    val playedAudioLimit: Long

    fun download(items: List<DownloadItem>)
    fun cancel(item: DownloadItem)
    fun cancelAll()
    fun pause()
    fun resume()

    /** Tells the Downloads screen to measure the files again, after something deleted some. */
    fun filesChanged()

    /** The bytes of the automatic saves: notes opened and ayat played online. Blocks. */
    fun cacheBytes(): Long

    /** Deletes the automatic saves. Downloads stay. Blocks. */
    fun clearCache()
}

/** On-device recognition of recitation from memory. Audio stays on the device. */
interface RecitationRecognition {
    /** Whether this device can run the recognizer and this build carries its models. */
    val available: Boolean

    /** Loads the recognizer and the speech detector if they aren't loaded yet. False when the recognizer can't run. */
    suspend fun prepare(): Boolean

    /**
     * Listens from the microphone in [scope], expecting the words [guide] gives. Each callback runs on the main
     * thread: [onPreview] with the words heard so far in a piece of speech, [onPiece] with a finished piece, whether
     * the reciter paused after it, and how long the audio and its recognition took, then [onSilence] after a long
     * silence and [onError] when the microphone fails. Call after [prepare] returned true, holding the microphone
     * permission.
     */
    fun listen(
        scope: CoroutineScope,
        guide: () -> RecitationGuide,
        onPreview: (List<HeardWord>) -> Unit,
        onPiece: (words: List<HeardWord>, paused: Boolean, audioSeconds: Float, seconds: Float) -> Unit,
        onSilence: () -> Unit,
        onError: () -> Unit
    ): Listening

    /** Stops listening and frees the models' memory. */
    fun release()

    fun interface Listening {
        fun stop()
    }
}

/** The microphone permission recitation needs. */
interface MicrophoneAccess {
    fun granted(): Boolean

    /** A request for the permission, to launch after the app has explained why. Reports whether it was granted. */
    @Composable
    fun rememberRequest(onResult: (granted: Boolean) -> Unit): () -> Unit
}
