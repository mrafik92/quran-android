package io.github.mrafik92.quran

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okio.Path
import org.jetbrains.compose.resources.getString
import platform.AVFoundation.AVAudioTimePitchAlgorithmTimeDomain
import platform.AVFoundation.AVPlayerItem
import platform.AVFoundation.AVPlayerItemDidPlayToEndTimeNotification
import platform.AVFoundation.AVPlayerItemFailedToPlayToEndTimeNotification
import platform.AVFoundation.AVPlayerItemStatusFailed
import platform.AVFoundation.AVPlayerItemStatusReadyToPlay
import platform.AVFoundation.AVPlayerItemStatusUnknown
import platform.AVFoundation.AVPlayerRateDidChangeNotification
import platform.AVFoundation.AVPlayerTimeControlStatusPlaying
import platform.AVFoundation.AVQueuePlayer
import platform.AVFoundation.addPeriodicTimeObserverForInterval
import platform.AVFoundation.audioTimePitchAlgorithm
import platform.AVFoundation.currentTime
import platform.AVFoundation.defaultRate
import platform.AVFoundation.duration
import platform.AVFoundation.pause
import platform.AVFoundation.play
import platform.AVFoundation.rate
import platform.AVFoundation.seekToTime
import platform.AVFoundation.timeControlStatus
import platform.CoreMedia.CMTime
import platform.CoreMedia.CMTimeGetSeconds
import platform.CoreMedia.CMTimeMakeWithSeconds
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSOperationQueue
import platform.Foundation.NSURL
import platform.UIKit.UIApplication
import platform.UIKit.UIBackgroundTaskInvalid
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue

/**
 * Recitation on iOS, behaving as Android's player does with the same calls: one [AVPlayerItem] per ayah in an
 * [AVQueuePlayer], each ayah's file from the reciter's [AudioHost], a repeat range that loops, and the ayah before
 * the queue added when Previous is pressed at its start. It keeps playing with the screen locked, shows the ayah and
 * reciter on the lock screen and in Control Center, and pauses for calls and when headphones are unplugged.
 *
 * Each ayah plays from a file: the downloaded one when the reciter's ayah is in [store], otherwise one fetched into
 * [cache], which keeps what was heard for replay offline. While an ayah plays the next is fetched and queued behind
 * it, so ayat follow each other without a gap.
 *
 * Every call and callback runs on the main thread.
 */
@OptIn(ExperimentalForeignApi::class)
class IosRecitationPlayer(
    private val store: OfflineStore,
    private val keepScreenOn: (Boolean) -> Unit,
    private val cache: PlayedAudioCache = PlayedAudioCache(),
    private val settings: ReaderSettings = ReaderSettings(UserDefaultsPreferences("reader"))
) : RecitationPlayer {
    private enum class Phase { Idle, Loading, Ready, Ended, Failed }

    /** An ayah's file in the player's queue behind the one playing. */
    private class Queued(val index: Int, val reciter: Reciter, val item: AVPlayerItem, val file: Path)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val player = AVQueuePlayer()
    private val mutable = MutableStateFlow(PlayerState(speed = settings.playbackSpeed))
    override val state: StateFlow<PlayerState> = mutable.asStateFlow()

    private var queue: AyahQueue? = null
    private var phase = Phase.Idle
    private var playWhenReady = false
    private var speed = settings.playbackSpeed
    private var error: PlayerError? = null

    private var currentItem: AVPlayerItem? = null
    private var currentFile: Path? = null
    private var next: Queued? = null

    /** Counts the times the queue was loaded again, so a fetch that finishes for an older load is dropped. */
    private var loads = 0

    /** Where a failed ayah stopped, for Retry, or where a reloaded ayah starts once its file is ready. */
    private var startAt = 0.0
    private var resumeAfterInterruption = false

    /** The ayat being fetched, shared by the load that plays one and the one that queues it next. */
    private val fetches = mutableMapOf<Path, Deferred<Path>>()

    private var titleFormat: String? = null
    private var reciterNames = emptyMap<Reciter, String>()

    /** Waits for each item's file to open, to start a reloaded ayah where it stopped or report a broken file. */
    private val watches = mutableMapOf<AVPlayerItem, Job>()

    private val session = PlaybackSession(
        onInterrupted = {
            if (playWhenReady) {
                resumeAfterInterruption = true
                pause()
            }
        },
        onInterruptionEnded = { shouldResume ->
            if (shouldResume && resumeAfterInterruption) resume()
            resumeAfterInterruption = false
        },
        onHeadphonesUnplugged = ::pause
    )

    private val nowPlaying = NowPlaying(object : RemoteControls {
        override val hasQueue get() = queue != null
        override fun play() = resume()
        override fun pause() = this@IosRecitationPlayer.pause()
        override fun toggle() = if (playWhenReady && phase != Phase.Ended) pause() else resume()
        override fun next() = nextAyah()

        // Media3's lock-screen Previous: back to the start of the ayah once it has played a few seconds.
        override fun previous() = if (elapsed() > 3.0 || queue?.hasPrevious != true) seek(0.0) else previousAyah()
        override fun seek(seconds: Double) = this@IosRecitationPlayer.seek(seconds)
    })

    init {
        player.defaultRate = speed
        // The bar's Play and Pause and the lock screen's position follow the player. The periodic observer also
        // runs whenever playback starts, stops or jumps.
        player.addPeriodicTimeObserverForInterval(CMTimeMakeWithSeconds(1.0, 1000), dispatch_get_main_queue()) { _ -> publish() }
        val center = NSNotificationCenter.defaultCenter
        center.addObserverForName(AVPlayerRateDidChangeNotification, player, NSOperationQueue.mainQueue) { _ -> publish() }
        center.addObserverForName(AVPlayerItemDidPlayToEndTimeNotification, null, NSOperationQueue.mainQueue) { note ->
            (note?.`object` as? AVPlayerItem)?.let(::ended)
        }
        center.addObserverForName(AVPlayerItemFailedToPlayToEndTimeNotification, null, NSOperationQueue.mainQueue) { note ->
            (note?.`object` as? AVPlayerItem)?.let(::itemFailed)
        }
        scope.launch {
            titleFormat = getString(Res.string.surah_ayah)
            reciterNames = Reciter.entries.associateWith { getString(it.label) }
            publish()
        }
    }

    override fun play(reciter: Reciter, surah: Surah, range: IntRange, repeat: Boolean) {
        error = null
        queue = AyahQueue.of(reciter, surah, range, repeat) ?: return stop()
        playWhenReady = true
        if (!session.activate()) {
            error = PlayerError.PlayerUnavailable
            phase = Phase.Idle
            clearItems()
            publish()
            return
        }
        load()
    }

    override fun pause() {
        playWhenReady = false
        player.pause()
        publish()
    }

    override fun resume() {
        if (queue == null) return
        playWhenReady = true
        resumeAfterInterruption = false
        session.activate()
        when (phase) {
            // As Media3 does for Play: a finished queue plays its last ayah again, and a failed one tries again.
            Phase.Ended -> load()
            Phase.Failed -> retry()
            Phase.Ready -> player.play()
            // The audio session refused to start when Play was pressed, so nothing is loaded yet.
            Phase.Idle -> load()
            Phase.Loading -> {}
        }
        publish()
    }

    override fun previousAyah() {
        queue = queue?.previous() ?: return
        load()
    }

    override fun nextAyah() {
        queue = queue?.next() ?: return
        load()
    }

    override fun stop() {
        loads++
        clearItems()
        queue = null
        phase = Phase.Idle
        playWhenReady = false
        resumeAfterInterruption = false
        error = null
        session.deactivate()
        nowPlaying.clear()
        publish()
    }

    /** Another reciter's recording has different timing, so the ayah starts again from its beginning. */
    override fun switchReciter(reciter: Reciter) {
        val current = queue ?: return
        queue = current.copy(reciter = reciter)
        error = null
        load()
    }

    override fun setSpeed(speed: Float) {
        this.speed = speed
        // The default rate is what play() starts at. Each item stretches time without changing the pitch.
        player.defaultRate = speed
        if (player.rate != 0f) player.rate = speed
        publish()
    }

    override fun retry() {
        if (queue == null) return
        error = null
        playWhenReady = true
        session.activate()
        load(startAt)
    }

    /** Plays the queue's current ayah from [position] seconds, once its file is on the device. */
    private fun load(position: Double = 0.0) {
        val current = queue ?: return
        val load = ++loads
        clearItems()
        phase = Phase.Loading
        // Next, Previous or the end of an ayah moves on from a failed one, as Retry does.
        error = null
        startAt = position
        publish()
        scope.launch {
            val file = try {
                // Locked, the app keeps running only while audio plays, so the fetch asks for time to finish.
                inBackgroundTask { audioFile(current.reciter, current.current) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                if (load == loads) failed()
                return@launch
            }
            if (load != loads) return@launch
            val item = item(file)
            currentItem = item
            currentFile = file
            player.insertItem(item, afterItem = null)
            phase = Phase.Ready
            if (playWhenReady) player.play() else player.pause()
            started(current.current, file)
            publish()
            queueNext()
        }
    }

    /** Fetches the ayah after the current one and queues it behind it. A failure waits until that ayah is due. */
    private fun queueNext() {
        val current = queue ?: return
        val index = current.nextIndex ?: return
        val load = loads
        scope.launch {
            val file = try {
                audioFile(current.reciter, current.key(index))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                return@launch
            }
            if (load != loads || queue != current || next != null) return@launch
            val playing = currentItem ?: return@launch
            val item = item(file)
            if (!player.canInsertItem(item, afterItem = playing)) {
                forget(item)
                return@launch
            }
            player.insertItem(item, afterItem = playing)
            next = Queued(index, current.reciter, item, file)
        }
    }

    /** The downloaded file for the ayah, or the cached one, fetched first when it isn't on the device yet. */
    private suspend fun audioFile(reciter: Reciter, key: VerseKey): Path {
        withContext(IoDispatcher) {
            store.downloadedAudio(reciter.url(key))
                // Marked as played at once, so a trim running now doesn't take the file about to play.
                ?: cache.cached(reciter, key)?.also(cache::played)
        }?.let { return it }
        val target = cache.file(reciter, key)
        val fetch = fetches[target] ?: scope.async {
            try {
                cache.fetch(reciter, key).also { trimCache(it) }
            } finally {
                fetches.remove(target)
            }
        }.also { fetches[target] = it }
        return fetch.await()
    }

    /** Brings the cache within its limit, sparing the ayah playing, the one queued and [fetched], about to play. */
    private suspend fun trimCache(fetched: Path) {
        val keep = setOfNotNull(currentFile, next?.file, fetched)
        withContext(IoDispatcher) { cache.trim(keep) }
    }

    /** The ayah [key] began to play from [file]. It becomes the reading position, as on Android. */
    private fun started(key: VerseKey, file: Path) {
        settings.saveReadingPosition(key, highlight = true)
        scope.launch(IoDispatcher) { cache.played(file) }
    }

    private fun ended(item: AVPlayerItem) {
        if (item != currentItem) return
        val current = queue ?: return
        forget(item)
        val following = current.next()
        if (following == null) {
            currentItem = null
            phase = Phase.Ended
            publish()
            return
        }
        queue = following
        val queued = next
        if (queued != null && queued.index == following.index && queued.reciter == following.reciter) {
            // The player has moved on to the queued item by itself.
            next = null
            currentItem = queued.item
            currentFile = queued.file
            started(following.current, queued.file)
            publish()
            queueNext()
        } else {
            load()
        }
    }

    private fun itemFailed(item: AVPlayerItem) {
        when (item) {
            currentItem -> {
                startAt = elapsed()
                // A file that can't be played is fetched again on Retry rather than failing the same way.
                currentFile?.takeIf(cache::contains)?.let(::deleteQuietly)
                failed()
            }
            next?.item -> {
                player.removeItem(item)
                forget(item)
                next?.file?.takeIf(cache::contains)?.let(::deleteQuietly)
                next = null
            }
        }
    }

    private fun failed() {
        clearItems()
        phase = Phase.Failed
        error = PlayerError.PlaybackFailed
        publish()
    }

    /** Reports a file that can't be played, and starts a reloaded ayah where it stopped once its file is open. */
    private fun watch(item: AVPlayerItem) {
        watches[item] = scope.launch {
            while (item.status == AVPlayerItemStatusUnknown) delay(50)
            watches.remove(item)
            when (item.status) {
                AVPlayerItemStatusFailed -> itemFailed(item)
                AVPlayerItemStatusReadyToPlay -> if (item == currentItem && startAt > 0.0) {
                    seek(startAt)
                    startAt = 0.0
                }
            }
            publish()
        }
    }

    private fun seek(seconds: Double) {
        if (phase != Phase.Ready) return
        player.seekToTime(CMTimeMakeWithSeconds(seconds, 1000)) { _ ->
            dispatch_async(dispatch_get_main_queue()) { publish() }
        }
    }

    private fun item(file: Path): AVPlayerItem {
        val item = AVPlayerItem(uRL = NSURL.fileURLWithPath(file.toString()))
        item.audioTimePitchAlgorithm = AVAudioTimePitchAlgorithmTimeDomain
        watch(item)
        return item
    }

    private fun forget(item: AVPlayerItem) {
        watches.remove(item)?.cancel()
    }

    private fun clearItems() {
        player.pause()
        player.removeAllItems()
        watches.keys.toList().forEach(::forget)
        currentItem = null
        currentFile = null
        next = null
    }

    private fun deleteQuietly(file: Path) {
        runCatching { SystemFiles.delete(file, mustExist = false) }
    }

    private fun elapsed(): Double = player.currentTime().seconds() ?: 0.0

    private fun publish() {
        val current = queue
        val active = current != null && (phase == Phase.Loading || phase == Phase.Ready)
        // Keep the page visible while recitation runs, including fetching the next ayah, as on Android.
        keepScreenOn(playWhenReady && active)
        val title = current?.let { title(it.surah, it.current.ayah) }
        val playing = phase == Phase.Ready && player.timeControlStatus == AVPlayerTimeControlStatusPlaying
        mutable.value = PlayerState(
            playing = playing,
            active = active,
            repeating = current?.repeat == true,
            hasPreviousAyah = current?.hasPrevious == true,
            hasNextAyah = current?.hasNext == true,
            title = title,
            reciter = current?.reciter,
            range = current?.range,
            // Keep the ayah marked while paused or fetching, and clear it once recitation ends or stops.
            recitingAyah = current?.current?.takeIf { active },
            speed = speed,
            error = error
        )
        if (current == null || title == null) return
        nowPlaying.show(
            NowPlayingItem(
                title = title,
                reciter = reciterNames[current.reciter].orEmpty(),
                surah = current.surah.arabic,
                index = current.index,
                count = current.ayat.size,
                duration = currentItem?.duration?.seconds(),
                elapsed = if (currentItem != null) elapsed() else 0.0,
                rate = if (playing) player.rate else 0f,
                speed = speed
            ),
            hasPrevious = current.hasPrevious,
            hasNext = current.hasNext
        )
    }

    private fun title(surah: Surah, ayah: Int): String {
        val number = arabicNumber(ayah)
        return titleFormat?.replace("%1\$s", surah.arabic)?.replace("%2\$s", number) ?: "${surah.arabic}، $number"
    }
}

/** The time in seconds, or null when it is indefinite, as an item's duration is before it loads. */
@OptIn(ExperimentalForeignApi::class)
private fun kotlinx.cinterop.CValue<CMTime>.seconds(): Double? = CMTimeGetSeconds(this).takeIf { it.isFinite() }

/** Runs [block] with background time from iOS, so it can finish when the screen locks between two ayat. */
private suspend fun <T> inBackgroundTask(block: suspend () -> T): T {
    val app = UIApplication.sharedApplication
    var task = UIBackgroundTaskInvalid
    fun end() {
        if (task != UIBackgroundTaskInvalid) app.endBackgroundTask(task)
        task = UIBackgroundTaskInvalid
    }
    task = app.beginBackgroundTaskWithName("Recitation", expirationHandler = { end() })
    try {
        return block()
    } finally {
        end()
    }
}
