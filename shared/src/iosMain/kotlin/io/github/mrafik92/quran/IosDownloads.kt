package io.github.mrafik92.quran

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okio.Path
import okio.Path.Companion.toPath
import platform.Foundation.NSBundle
import platform.Foundation.NSCachesDirectory
import platform.Foundation.NSFileManager
import platform.Foundation.NSLog
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSOperationQueue
import platform.Foundation.NSString
import platform.Foundation.NSUserDomainMask
import platform.Network.nw_path_get_status
import platform.Network.nw_path_monitor_create
import platform.Network.nw_path_monitor_set_queue
import platform.Network.nw_path_monitor_set_update_handler
import platform.Network.nw_path_monitor_start
import platform.Network.nw_path_status_satisfied
import platform.UIKit.UIApplication
import platform.UIKit.UIApplicationDidBecomeActiveNotification
import platform.UIKit.UIApplicationState
import platform.UIKit.UIApplicationWillResignActiveNotification
import platform.UIKit.UIBackgroundTaskInvalid
import platform.darwin.dispatch_get_main_queue

/**
 * Downloads on iOS, the counterpart of Android's `DownloadQueue` and `DownloadService`: the Downloads screen's queue,
 * worked through one item at a time in order. A reciter's ayat download in a background `NSURLSession`
 * ([BackgroundAudioSession]), so they go on while the app is suspended or closed, and the session hands back what
 * finished when the app runs again. Translations and tafseers download surah by surah through the shared providers,
 * as on Android, while the app runs.
 *
 * The app delegate calls [start] at launch and passes [handleBackgroundEvents] the session events iOS wakes the app
 * for. Everything here runs on the main thread, apart from file and network work on [IoDispatcher].
 */
@OptIn(ExperimentalForeignApi::class)
object IosDownloads : Downloads {
    override val store = OfflineStore(offlineDirectory())
    override val playedAudioLimit = 250_000_000L

    private val queue = IosDownloadQueue(UserDefaultsPreferences("downloads"))
    override val state: StateFlow<DownloadsState> get() = queue.state

    private val sessionIdentifier = "${NSBundle.mainBundle.bundleIdentifier ?: "io.github.mrafik92.quran"}.downloads"
    private val scope = MainScope()
    private val assets = IosAssets()
    private val online = MutableStateFlow(true)
    private val audio by lazy {
        BackgroundAudioSession(sessionIdentifier, store, resumeDirectory()) { directory ->
            queue.state.value.queue.any { it is DownloadItem.Recitation && it.reciter.directory == directory }
        }
    }
    private var started = false

    /** Whether the app is leaving the screen, from when it stops being active until it is active again. */
    private var leaving = false
    private var job: Job? = null

    /** The completion handlers iOS passed for session events, called once the queue has caught up with them. */
    private val eventHandlers = mutableListOf<() -> Unit>()

    /** Whether the session finished delivering events while no handler was waiting, since the app was last active. */
    private var eventsFinishedEarly = false

    /** Reconnects to the background session, picking up what it did while the app was closed, and runs the queue. */
    fun start() {
        if (started) return
        started = true
        watchNetwork()
        audio.onEventsFinished = ::eventsDelivered
        // In the background iOS suspends the app, so the session is given enough files to go on with by itself. They
        // are added while the app is still active: iOS holds back transfers an app adds from the background.
        observe(UIApplicationWillResignActiveNotification) {
            leaving = true
            audio.wake()
        }
        observe(UIApplicationDidBecomeActiveNotification) {
            leaving = false
            eventsFinishedEarly = false
            audio.foreground()
        }
        audio.reconnect {
            scope.launch {
                queue.state.map { state -> state.queue.firstOrNull().takeUnless { state.paused } }
                    .distinctUntilChanged()
                    .collect(::work)
            }
        }
    }

    /**
     * For the app delegate's `application(_:handleEventsForBackgroundURLSession:completionHandler:)`. [completion]
     * runs once the session has delivered its events and the queue has given it the next files.
     */
    fun handleBackgroundEvents(identifier: String, completion: () -> Unit) {
        if (identifier != sessionIdentifier) {
            completion()
            return
        }
        eventHandlers += completion
        start()
        // The session may have delivered its events before iOS handed over the handler.
        if (eventsFinishedEarly) {
            eventsFinishedEarly = false
            eventsDelivered()
        }
    }

    override fun download(items: List<DownloadItem>) {
        start()
        queue.download(items)
    }

    override fun cancel(item: DownloadItem) = queue.cancel(item)
    override fun cancelAll() = queue.cancelAll()
    override fun pause() = queue.pause()

    override fun resume() {
        start()
        queue.resume()
    }

    override fun filesChanged() = queue.filesChanged()

    /** Notes saved from reading, and ayat the player saved while playing online. */
    override fun cacheBytes(): Long {
        val audioCache = store.audioCacheDirectory
        val audioBytes = if (store.files.metadataOrNull(audioCache)?.isDirectory == true) {
            store.files.listRecursively(audioCache).filter(store::isFile).sumOf { store.files.metadataOrNull(it)?.size ?: 0L }
        } else 0L
        return store.textCacheBytes() + audioBytes
    }

    override fun clearCache() {
        store.clearTextCache()
        store.files.deleteRecursively(store.audioCacheDirectory, mustExist = false)
    }

    private fun work(next: DownloadItem?) {
        val previous = job
        if (next == null) {
            previous?.cancel()
            // Paused or emptied: transfers left from an earlier run stop too, keeping resume data if still wanted.
            audio.stopAdoptedExcept(null)
            return
        }
        audio.stopUnwanted()
        job = scope.launch {
            previous?.cancelAndJoin()
            queue.started(next)
            val background = beginBackgroundTime()
            try {
                when (next) {
                    is DownloadItem.Recitation -> downloadRecitation(next)
                    is DownloadItem.Text -> downloadEdition(next)
                }
                queue.finished(next)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                // NSLog's arguments must be Objective-C objects: a Kotlin string passed as a vararg crashes it.
                @Suppress("CAST_NEVER_SUCCEEDS")
                NSLog("%@", "Download of ${next.id} failed: $error" as NSString)
                queue.failed(next, noSpace = error.isNoSpace())
            } finally {
                queue.stopped(next)
                background()
            }
        }
    }

    private suspend fun downloadRecitation(item: DownloadItem.Recitation) = coroutineScope {
        val reciter = item.reciter
        val keys = withContext(IoDispatcher) { loadSurahs(assets) }
            .flatMap { surah -> (1..surah.count).map { VerseKey(surah.number, it) } }
        val (usage, missing) = withContext(IoDispatcher) {
            store.audioUsage(reciter.directory, keys.size) to
                keys.filterNot { store.isFile(store.audioFile(reciter.directory, it.surah, it.ayah)) }
        }
        var done = keys.size - missing.size
        var savedBytes = usage.bytes
        var arriving = 0L
        fun report() = queue.progressed(item, DownloadProgress(done, keys.size, savedBytes + arriving))
        report()
        // The session waits for a connection by itself, and the screen says so meanwhile.
        val watching = launch { online.collect { queue.waiting(!it) } }
        audio.download(
            reciter, missing, online,
            window = { if (leaving || !appActive()) BackgroundFiles else ForegroundFiles },
            onSaved = { bytes ->
                done++
                savedBytes += bytes
                report()
            },
            onBytes = { bytes ->
                arriving = bytes
                report()
            }
        )
        watching.cancel()
    }

    private suspend fun downloadEdition(item: DownloadItem.Text) {
        val surahs = withContext(IoDispatcher) { loadSurahs(assets) }
        withContext(IoDispatcher) {
            downloadEditionFiles(store, item.edition, surahs, retry, read = item.edition::read) { usage ->
                queue.progressed(item, DownloadProgress(usage.files, surahs.size, usage.bytes))
            }
        }
    }

    private val retry = object : Retry {
        override suspend fun <T> run(block: suspend () -> T): T = retrying(block)
    }

    /**
     * Runs [block] until it succeeds, as Android's download service does. Without a connection it waits for one,
     * however long that takes. Other failures are tried a few more times, further apart each time.
     */
    private suspend fun <T> retrying(block: suspend () -> T): T {
        var failures = 0
        while (true) {
            currentCoroutineContext().ensureActive()
            try {
                return block()
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                if (error.isNoSpace()) throw NoSpaceException()
                if (error is HttpStatusException && error.status in 400..499 && error.status != 408 && error.status != 429) throw error
                if (!online.value) {
                    queue.waiting(true)
                    online.first { it }
                    queue.waiting(false)
                    continue
                }
                if (++failures >= 5) throw error
                delay(2_000L shl failures)
            }
        }
    }

    /** The session is done with the events iOS woke the app for: tell iOS once the queue has caught up. */
    private fun eventsDelivered() {
        if (eventHandlers.isEmpty()) {
            eventsFinishedEarly = !appActive()
            return
        }
        scope.launch {
            withTimeoutOrNull(10_000) {
                combine(audio.settled, queue.state) { settled, state ->
                    settled || state.paused || state.queue.firstOrNull() !is DownloadItem.Recitation
                }.first { it }
            }
            val handlers = eventHandlers.toList()
            eventHandlers.clear()
            handlers.forEach { it() }
        }
    }

    private fun observe(name: String?, action: () -> Unit) {
        NSNotificationCenter.defaultCenter.addObserverForName(name, null, NSOperationQueue.mainQueue) { action() }
    }

    private fun watchNetwork() {
        val monitor = nw_path_monitor_create()
        nw_path_monitor_set_update_handler(monitor) { path -> online.value = nw_path_get_status(path) == nw_path_status_satisfied }
        nw_path_monitor_set_queue(monitor, dispatch_get_main_queue())
        nw_path_monitor_start(monitor)
    }

    /**
     * Asks iOS for time to finish the current item after the app leaves the screen, which lets a translation finish
     * and a reciter hand the session its next files. Returns the call that gives the time back.
     */
    private fun beginBackgroundTime(): () -> Unit {
        val application = UIApplication.sharedApplication
        var task = UIBackgroundTaskInvalid
        fun end() {
            if (task != UIBackgroundTaskInvalid) application.endBackgroundTask(task)
            task = UIBackgroundTaskInvalid
        }
        task = application.beginBackgroundTaskWithName("downloads") { end() }
        return ::end
    }

    private fun appActive() = UIApplication.sharedApplication.applicationState == UIApplicationState.UIApplicationStateActive

    /** Files the session holds at once while the app is on screen: four, as Android downloads four at a time. */
    private const val ForegroundFiles = 4

    /**
     * Files handed to the session as the app leaves the screen, a few hundred megabytes, so it can go on for a long
     * while without the app. Files added later, from the background, iOS runs only when it sees fit.
     */
    private const val BackgroundFiles = 1024
}

/** Runs a step of a download until it succeeds, or until it is given up by throwing. */
internal interface Retry {
    suspend fun <T> run(block: suspend () -> T): T
}

/**
 * Downloads [edition] surah by surah into [store], skipping surahs already there, as Android's download service
 * does: each surah's notes are fetched with [read] and saved as a `.notes` file, and the edition's record is written
 * last. [retry] runs each network and file step until it succeeds or gives up. [report] receives the usage after
 * each surah.
 */
internal suspend fun downloadEditionFiles(
    store: OfflineStore,
    edition: Edition,
    surahs: List<Surah>,
    retry: Retry,
    read: suspend (Surah) -> Map<Int, StudyNote>,
    record: suspend () -> EditionRecord = { editionRecord(edition) },
    report: (OfflineUsage) -> Unit
) {
    report(store.textUsage(edition.key, surahs.size))
    val version = retry.run(record)
    for (surah in surahs) {
        if (store.isFile(store.downloadedNotes(edition.key, surah.number))) continue
        val notes = retry.run { read(surah) }
        retry.run { store.saveDownloadedNotes(edition.key, surah.number, notes) }
        report(store.textUsage(edition.key, surahs.size))
    }
    store.writeEditionRecord(edition.key, version)
}

/** The version of [edition] being downloaded, as its provider publishes it, as Android records it. */
private suspend fun editionRecord(edition: Edition): EditionRecord {
    val now = currentTimeMillis()
    if (edition.provider == EditionProvider.QuranCom) return EditionRecord(edition.provider.name, "", null, now)
    // QuranEnc lists the translations with their versions. The Arabic tafseers are not in that list, so they record
    // the version the app credits.
    val list = fetchText("https://quranenc.com/api/v1/translations/list")
    return quranEncEditionRecord(list, edition.key, edition.provider.name, edition.version, now)
}

/** Where stopped transfers keep their resume data. Losing it only means a file starts over. */
@OptIn(ExperimentalForeignApi::class)
private fun resumeDirectory(): Path = checkNotNull(
    NSFileManager.defaultManager.URLForDirectory(NSCachesDirectory, NSUserDomainMask, null, true, null)?.path
).toPath() / "download-resume"
