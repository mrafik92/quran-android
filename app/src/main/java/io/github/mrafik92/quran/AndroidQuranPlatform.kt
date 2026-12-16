package io.github.mrafik92.quran

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import android.view.WindowManager
import android.view.accessibility.AccessibilityManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import okio.Path.Companion.toOkioPath

/**
 * The shared screens' platform on Android, for one activity: recitation through the media session that
 * [RecitationService] runs, downloads through [DownloadQueue] and [DownloadService], and Whisper for recitation
 * from memory.
 */
internal class AndroidQuranPlatform(
    private val activity: ComponentActivity,
    /** The loaded surahs, which the player needs to add the ayah before its queue. */
    surahs: () -> List<Surah>?,
    playbackSpeed: Float
) : QuranPlatform {
    override val assets = AndroidAssets(activity.assets)
    override val pageFonts = AndroidPageFonts(activity)
    override val player = AndroidRecitationPlayer(activity, surahs, playbackSpeed, ::keepScreenOn)
    override val downloads = AndroidDownloads(activity, notificationPermission(activity))
    override val recognition = AndroidRecitationRecognition(activity.applicationContext)
    override val microphone = AndroidMicrophoneAccess(activity)
    override val filesDirectory = activity.filesDir.toOkioPath()

    override fun online() = Offline.online(activity)
    override fun onMeteredNetwork() = Offline.onMeteredNetwork(activity)
    override fun freeBytes() = Offline.freeBytes(activity)
    override fun formatBytes(bytes: Long) = formatBytes(activity, bytes)
    override fun formatPercent(fraction: Float) = percent(fraction)

    override fun isScreenReaderOn() =
        activity.getSystemService(AccessibilityManager::class.java)?.isTouchExplorationEnabled == true

    override fun announce(message: String) {
        @Suppress("DEPRECATION")
        activity.window.decorView.announceForAccessibility(message)
    }

    override fun showMessage(message: String) = Toast.makeText(activity, message, Toast.LENGTH_SHORT).show()

    override fun keepScreenOn(on: Boolean) {
        if (on) activity.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else activity.window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    override fun hideSystemBars(hidden: Boolean) {
        WindowCompat.getInsetsController(activity.window, activity.window.decorView).run {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            if (hidden) hide(WindowInsetsCompat.Type.systemBars()) else show(WindowInsetsCompat.Type.systemBars())
        }
    }

    override fun logRecitation(message: () -> String) {
        if (Log.isLoggable(RecitationTag, Log.DEBUG)) Log.d(RecitationTag, message())
    }

    private companion object {
        /** Read with `adb logcat -s Recitation`, after `adb shell setprop log.tag.Recitation DEBUG`. */
        const val RecitationTag = "Recitation"
    }
}

/**
 * Recitation through a [MediaController] connected to [RecitationService], which keeps playing with the
 * lock-screen controls and in the car after the activity is gone.
 */
internal class AndroidRecitationPlayer(
    private val context: Context,
    private val surahs: () -> List<Surah>?,
    playbackSpeed: Float,
    private val keepScreenOn: (Boolean) -> Unit
) : RecitationPlayer {
    private val future = MediaController.Builder(context, SessionToken(context, ComponentName(context, RecitationService::class.java)))
        .buildAsync()
    private var controller: MediaController? = null
    private val mutable = MutableStateFlow(PlayerState())
    override val state: StateFlow<PlayerState> = mutable.asStateFlow()

    init {
        future.addListener({
            try {
                controller = future.get().also { player ->
                    player.setPlaybackSpeed(playbackSpeed)
                    update(player)
                    // A recreated activity (rotation, font size) reconnects to a player that may have already failed.
                    if (player.playerError != null) failed()
                    player.addListener(object : Player.Listener {
                        override fun onEvents(player: Player, events: Player.Events) = update(player)

                        override fun onPlayerError(error: PlaybackException) = failed()
                    })
                }
            } catch (_: Exception) {
                mutable.update { it.copy(error = PlayerError.ConnectFailed) }
            }
        }, ContextCompat.getMainExecutor(context))
    }

    private fun update(player: Player) {
        val active = player.playbackState == Player.STATE_READY || player.playbackState == Player.STATE_BUFFERING
        // Keep the page visible while recitation runs, including buffering between ayat.
        // Pausing or finishing hands the timeout back to the system.
        keepScreenOn(player.playWhenReady && active)
        // The queue's artist names the reciter actually playing, which can differ from the one now selected.
        val artist = player.mediaMetadata.artist?.toString()
        val count = player.mediaItemCount
        val first = if (count > 0) VerseKey.parse(player.getMediaItemAt(0).mediaId) else null
        val last = if (count > 0) VerseKey.parse(player.getMediaItemAt(count - 1).mediaId) else null
        val current = player.currentMediaItem?.mediaId?.let(VerseKey::parse)
        mutable.update {
            it.copy(
                playing = player.isPlaying,
                active = active,
                repeating = player.repeatMode == Player.REPEAT_MODE_ALL,
                speed = player.playbackParameters.speed,
                title = player.mediaMetadata.title?.toString(),
                reciter = Reciter.entries.firstOrNull { reciter -> context.getString(reciter.androidLabel) == artist },
                range = if (first != null && last != null) first.ayah..last.ayah else null,
                // Keep the ayah marked while paused or buffering, and clear it once recitation ends or stops.
                recitingAyah = current.takeIf { active },
                // The queue starts at the ayah that was played, so the ayah before it is added on demand.
                hasPreviousAyah = player.hasPreviousMediaItem() || (current != null && current.ayah > 1),
                hasNextAyah = player.hasNextMediaItem()
            )
        }
    }

    // The player keeps the failed queue and position, so Retry can prepare it again.
    private fun failed() = mutable.update { it.copy(error = PlayerError.PlaybackFailed) }

    override fun play(reciter: Reciter, surah: Surah, range: IntRange, repeat: Boolean) {
        val player = controller
        if (player == null) {
            mutable.update { it.copy(error = PlayerError.PlayerUnavailable) }
            return
        }
        mutable.update { it.copy(error = null) }
        player.repeatMode = if (repeat) Player.REPEAT_MODE_ALL else Player.REPEAT_MODE_OFF
        player.setMediaItems(range.map { reciter.item(context, surah, VerseKey(surah.number, it)) })
        player.prepare()
        player.play()
    }

    override fun pause() {
        controller?.pause()
    }

    override fun resume() {
        controller?.play()
    }

    /** Moves the reciter back one ayah. A repeat range wraps to its last ayah, as the player's queue does. */
    override fun previousAyah() {
        val player = controller ?: return
        if (player.hasPreviousMediaItem()) {
            player.seekToPreviousMediaItem()
            return
        }
        val key = player.currentMediaItem?.mediaId?.let(VerseKey::parse)?.takeIf { it.ayah > 1 } ?: return
        val surah = surahs()?.getOrNull(key.surah - 1) ?: return
        val reciter = state.value.reciter ?: return
        player.addMediaItem(0, reciter.item(context, surah, VerseKey(key.surah, key.ayah - 1)))
        player.seekToDefaultPosition(0)
    }

    override fun nextAyah() {
        controller?.seekToNextMediaItem()
    }

    override fun stop() {
        controller?.apply {
            stop()
            clearMediaItems()
            repeatMode = Player.REPEAT_MODE_OFF
        }
        mutable.update { it.copy(error = null) }
    }

    /** Another reciter's recording has different timing, so the position within the ayah can't carry over. */
    override fun switchReciter(reciter: Reciter) {
        val player = controller ?: return
        val keys = (0 until player.mediaItemCount).mapNotNull { VerseKey.parse(player.getMediaItemAt(it).mediaId) }
        val surah = keys.firstOrNull()?.let { surahs()?.getOrNull(it.surah - 1) } ?: return
        if (keys.any { it.surah != surah.number }) return
        val playing = player.playWhenReady
        player.setMediaItems(keys.map { reciter.item(context, surah, it) }, player.currentMediaItemIndex.coerceAtLeast(0), 0L)
        player.prepare()
        player.playWhenReady = playing
    }

    override fun setSpeed(speed: Float) {
        // ExoPlayer stretches time without changing pitch, so the reciter's voice stays natural.
        controller?.setPlaybackSpeed(speed)
    }

    override fun retry() {
        val player = controller ?: return
        mutable.update { it.copy(error = null) }
        player.prepare()
        player.play()
    }

    /**
     * Disconnects from the session. Leaving the app with Back ([finishing]) ends recitation too, unless a car is
     * playing it. Locking the screen or going Home does not finish the activity, so playback continues there.
     */
    fun release(finishing: Boolean) {
        if (finishing && controller?.sessionExtras?.getBoolean(CAR_CONNECTED) != true) controller?.run {
            stop()
            clearMediaItems()
        }
        MediaController.releaseFuture(future)
    }
}

/**
 * Asks for the notification permission that shows a download's progress, where Android 13 and later need it.
 * Without it a download still runs. Register it while the activity is created.
 */
private fun notificationPermission(activity: ComponentActivity): () -> Unit {
    val request = activity.registerForActivityResult(ActivityResultContracts.RequestPermission()) {}
    return {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(activity, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) request.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
}

/** The shared download queue and offline files, run by [DownloadService]. */
internal class AndroidDownloads(private val context: Context, private val askToNotify: () -> Unit) : Downloads {
    override val state get() = DownloadQueue.state
    override val store get() = Offline.store(context)
    override val playedAudioLimit get() = Offline.PlayedAudioLimit

    override fun download(items: List<DownloadItem>) {
        askToNotify()
        DownloadQueue.download(context, items)
    }
    override fun cancel(item: DownloadItem) = DownloadQueue.cancel(context, item)
    override fun cancelAll() = DownloadQueue.cancelAll(context)
    override fun pause() = DownloadQueue.pause(context)
    override fun resume() = DownloadQueue.resume(context)
    override fun filesChanged() = DownloadQueue.filesChanged()
    override fun cacheBytes() = Offline.cacheBytes(context)
    override fun clearCache() = Offline.clearCache(context)
}

/** Whisper and Silero through the app's native recognizer, listening with [RecitationListener]. */
internal class AndroidRecitationRecognition(private val context: Context) : RecitationRecognition {
    override val available = WhisperRecognizer.supported && WhisperRecognizer.hasModel(context.assets)

    private var recognizer: WhisperRecognizer? = null
    private var detector: SpeechDetector? = null

    override suspend fun prepare(): Boolean {
        val loaded = recognizer ?: withContext(Dispatchers.IO) {
            runCatching { WhisperRecognizer.load(context) }.getOrNull()
        }
        recognizer = loaded
        if (detector == null) detector = withContext(Dispatchers.IO) { runCatching { SpeechDetector.load(context) }.getOrNull() }
        return loaded != null
    }

    override fun listen(
        scope: CoroutineScope,
        guide: () -> RecitationGuide,
        onPreview: (List<HeardWord>) -> Unit,
        onPiece: (words: List<HeardWord>, paused: Boolean, audioSeconds: Float, seconds: Float) -> Unit,
        onSilence: () -> Unit,
        onError: () -> Unit
    ): RecitationRecognition.Listening {
        val loaded = checkNotNull(recognizer) { "Listening before the recognizer was prepared" }
        val listener = RecitationListener(
            loaded, detector, scope, guide, onPreview,
            { piece -> onPiece(piece.words, piece.paused, piece.timing.audioSeconds, piece.timing.seconds) },
            onSilence, onError
        )
        listener.start()
        return RecitationRecognition.Listening(listener::stop)
    }

    override fun release() {
        recognizer?.close()
        recognizer = null
        detector?.close()
        detector = null
    }
}

/** The RECORD_AUDIO runtime permission, requested through the activity result API. */
internal class AndroidMicrophoneAccess(private val context: Context) : MicrophoneAccess {
    override fun granted() =
        ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    @Composable
    override fun rememberRequest(onResult: (granted: Boolean) -> Unit): () -> Unit {
        val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission(), onResult)
        return { request.launch(Manifest.permission.RECORD_AUDIO) }
    }
}
