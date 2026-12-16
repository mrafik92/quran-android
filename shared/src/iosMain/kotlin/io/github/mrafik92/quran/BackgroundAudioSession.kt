package io.github.mrafik92.quran

import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.ObjCSignatureOverride
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import okio.FileSystem
import okio.IOException
import okio.Path
import okio.Path.Companion.toPath
import platform.Foundation.NSCocoaErrorDomain
import platform.Foundation.NSData
import platform.Foundation.NSError
import platform.Foundation.NSFileWriteOutOfSpaceError
import platform.Foundation.NSHTTPURLResponse
import platform.Foundation.NSMutableURLRequest
import platform.Foundation.NSOperationQueue
import platform.Foundation.NSPOSIXErrorDomain
import platform.Foundation.NSURL
import platform.Foundation.NSURLErrorCancelled
import platform.Foundation.NSURLErrorCannotWriteToFile
import platform.Foundation.NSURLErrorDomain
import platform.Foundation.NSURLRequestReloadIgnoringLocalCacheData
import platform.Foundation.NSURLSession
import platform.Foundation.NSURLSessionConfiguration
import platform.Foundation.NSURLSessionDownloadDelegateProtocol
import platform.Foundation.NSURLSessionDownloadTask
import platform.Foundation.NSURLSessionDownloadTaskResumeData
import platform.Foundation.NSURLSessionTask
import platform.Foundation.NSURLSessionTaskStateCompleted
import platform.Foundation.NSUnderlyingErrorKey
import platform.Foundation.dataWithContentsOfFile
import platform.Foundation.setValue
import platform.Foundation.writeToFile
import platform.UIKit.UIApplication
import platform.UIKit.UIApplicationState
import platform.darwin.NSObject
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue
import platform.posix.ENOSPC

/** One ayah's file of one reciter, as a background task names it in its description. */
internal data class AyahFile(val directory: String, val surah: Int, val ayah: Int) {
    val description get() = "$directory/$surah/$ayah"

    companion object {
        fun parse(description: String?): AyahFile? {
            val parts = description?.split('/')?.takeIf { it.size == 3 } ?: return null
            return AyahFile(parts[0], parts[1].toIntOrNull() ?: return null, parts[2].toIntOrNull() ?: return null)
        }
    }
}

/** What the background session reports about a file. */
internal sealed interface AudioEvent {
    /** The session task that fetched the file, so an event from one replaced since is told apart. */
    sealed interface OfTask : AudioEvent {
        val file: AyahFile
        val task: ULong
    }

    /** [bytes] of [file] have arrived so far. */
    data class Progress(override val file: AyahFile, override val task: ULong, val bytes: Long) : OfTask

    /** [file] is in place in the offline store. */
    data class Saved(override val file: AyahFile, override val task: ULong, val bytes: Long) : OfTask

    data class Failed(override val file: AyahFile, override val task: ULong, val error: Exception) : OfTask

    /** Nothing happened to a file, but the downloads should look again at how many files to keep running. */
    data object Wake : AudioEvent

    /** The app is back on screen: files the system held back while it was away start again now. */
    data object Foreground : AudioEvent
}

/** A failure the URL loading system reported, with its domain and code. */
internal class UrlSessionException(val domain: String, val code: Long, message: String, val noSpace: Boolean) : IOException(message)

/**
 * Ayah downloads in a background `NSURLSession`, which the system carries on while the app is suspended or after
 * it was closed, and which hands the finished files to the app when it runs again.
 *
 * Each finished file moves straight from the session's temporary file into its place in [store], keeping the hosts'
 * `SSSAAA.mp3` name, so the offline store only ever holds whole files. A transfer that stops partway leaves resume
 * data in [resumeDirectory], and the next try asks the host only for the rest. Its callbacks run on the main queue.
 */
@OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)
internal class BackgroundAudioSession(
    identifier: String,
    private val store: OfflineStore,
    private val resumeDirectory: Path,
    /** Whether the reciter kept in [directory] is still wanted. A file finishing for one that isn't is dropped. */
    private val wanted: (directory: String) -> Boolean
) {
    private val files: FileSystem get() = store.files
    private var listener: ((AudioEvent) -> Unit)? = null
    private var unprocessed = 0
    private val outcomes = mutableMapOf<ULong, Outcome>()
    private val delegate = Delegate()

    /** Tasks that kept going while the app wasn't running, until a download takes them on. */
    private val adopted = mutableMapOf<AyahFile, NSURLSessionDownloadTask>()

    /**
     * Whether a running [download] has dealt with every event the session delivered and started what it can.
     * The system waits for this, through [onEventsFinished], before it suspends an app it woke for the session.
     */
    private val mutableSettled = MutableStateFlow(false)
    val settled: StateFlow<Boolean> = mutableSettled

    /** Called when the session has delivered every event it held for an app the system launched for it. */
    var onEventsFinished: (() -> Unit)? = null

    private val session: NSURLSession = NSURLSession.sessionWithConfiguration(
        NSURLSessionConfiguration.backgroundSessionConfigurationWithIdentifier(identifier).apply {
            // Up to four files at a time, as on Android: each file is small, so one connection would mostly wait.
            HTTPMaximumConnectionsPerHost = 4
            sessionSendsLaunchEvents = true
            discretionary = false
            allowsCellularAccess = true
            URLCache = null
            requestCachePolicy = NSURLRequestReloadIgnoringLocalCacheData
        },
        delegate,
        NSOperationQueue.mainQueue
    )

    /**
     * Picks up the tasks the session still holds from an earlier run of the app, and calls [onReady] on the main
     * queue once it knows them. Tasks for a reciter that is no longer wanted are stopped.
     */
    fun reconnect(onReady: () -> Unit) {
        session.getTasksWithCompletionHandler { _, _, downloads ->
            val tasks = downloads.orEmpty().filterIsInstance<NSURLSessionDownloadTask>()
            dispatch_async(dispatch_get_main_queue()) {
                for (task in tasks) {
                    val file = AyahFile.parse(task.taskDescription) ?: continue
                    if (task.state == NSURLSessionTaskStateCompleted) continue
                    if (wanted(file.directory)) adopted[file] = task else task.cancel()
                }
                onReady()
            }
        }
    }

    /** Stops the tasks left from an earlier run for any reciter but [directory], keeping their resume data. */
    fun stopAdoptedExcept(directory: String?) {
        adopted.entries.removeAll { (file, task) ->
            (file.directory != directory).also { other -> if (other) stop(file, task) }
        }
    }

    /** Stops the tasks left from an earlier run for a reciter no longer wanted, and drops what they kept. */
    fun stopUnwanted() {
        adopted.entries.removeAll { (file, task) ->
            (!wanted(file.directory)).also { unwanted ->
                if (unwanted) {
                    task.cancel()
                    forget(file.directory)
                }
            }
        }
    }

    /** Makes a running [download] look again at how many files it keeps running, as when the app leaves the screen. */
    fun wake() = send(AudioEvent.Wake)

    /**
     * Tells a running [download] that the app is back on screen. iOS starts a transfer created while the app was in
     * the background only when it sees fit, such as on Wi-Fi and power, so the download starts again those that
     * haven't received anything yet.
     */
    fun foreground() = send(AudioEvent.Foreground)

    /**
     * Downloads [missing] ayat of [reciter] and returns once every one is in the offline store. [window] says how
     * many files to keep in the session at once. Without a connection the session waits for one by itself.
     * [onSaved] reports each file put in place and [onBytes] the bytes of the files still arriving.
     *
     * A file the host refuses with a 4xx status other than 408 or 429 fails the download at once, unless the refused
     * request went on from resume data, in which case the file starts over without it. Other failures
     * are tried again further apart each time, and after a file's fifth failure the download is given up.
     * Cancelling stops the running transfers, keeping their resume data while the reciter is still wanted.
     */
    suspend fun download(
        reciter: Reciter,
        missing: List<VerseKey>,
        online: StateFlow<Boolean>,
        window: () -> Int,
        onSaved: (bytes: Long) -> Unit,
        onBytes: (bytes: Long) -> Unit
    ) = coroutineScope {
        val directory = reciter.directory
        val pending = ArrayDeque(missing.map { AyahFile(directory, it.surah, it.ayah) })
        val running = mutableMapOf<AyahFile, NSURLSessionDownloadTask>()
        val arriving = mutableMapOf<AyahFile, Long>()
        val failures = mutableMapOf<AyahFile, Int>()
        /** Files whose running task went on from resume data an earlier try kept. */
        val resumed = mutableSetOf<AyahFile>()
        /** Files started over after a 416, which a fresh request without a range can't get again. */
        val restarted = mutableSetOf<AyahFile>()
        var waiting = 0
        val events = Channel<AudioEvent>(Channel.UNLIMITED)

        stopAdoptedExcept(directory)
        listener = { events.trySend(it) }
        // A task that ended before the listener was set reported to no one, so its file is looked at again. Those
        // still going report from now on: their callbacks run on the main queue, as this does.
        adopted.entries.removeAll { (file, task) ->
            pending.remove(file)
            if (task.state == NSURLSessionTaskStateCompleted) pending.addFirst(file) else running[file] = task
            true
        }
        unprocessed = 0
        // Tasks iOS held back while the app was away start again if it opened on screen.
        if (running.isNotEmpty() && UIApplication.sharedApplication.applicationState == UIApplicationState.UIApplicationStateActive) {
            events.trySend(AudioEvent.Foreground)
        }

        /** Tries [file] again once [wait] returns. */
        fun later(file: AyahFile, wait: suspend () -> Unit) {
            waiting++
            launch {
                wait()
                waiting--
                pending.addFirst(file)
                events.trySend(AudioEvent.Wake)
            }
        }

        try {
            while (true) {
                while (running.size < window() && pending.isNotEmpty()) {
                    val file = pending.removeFirst()
                    val target = store.audioFile(directory, file.surah, file.ayah)
                    // A transfer from before the app was closed may have put it in place since.
                    if (store.isFile(target)) onSaved(files.metadataOrNull(target)?.size ?: 0L)
                    else {
                        if (files.exists(resumeFile(file))) resumed += file else resumed -= file
                        running[file] = start(file, reciter.url(VerseKey(file.surah, file.ayah)))
                    }
                }
                if (running.isEmpty() && pending.isEmpty() && waiting == 0) {
                    // Every file is in place, so what earlier tries kept for resuming is of no further use.
                    forget(directory)
                    break
                }
                mutableSettled.value = unprocessed == 0
                val event = events.receive()
                if (event is AudioEvent.OfTask) unprocessed = (unprocessed - 1).coerceAtLeast(0)
                mutableSettled.value = false
                // Only the task now fetching a file speaks for it: one stopped or replaced since is past.
                if (event is AudioEvent.OfTask && running[event.file]?.taskIdentifier != event.task) continue
                when (event) {
                    AudioEvent.Wake -> {}
                    AudioEvent.Foreground -> {
                        val held = running.filterValues { it.countOfBytesReceived == 0L }.keys
                            .sortedWith(compareBy({ it.surah }, { it.ayah }))
                        held.forEach { file -> running.remove(file)?.cancel() }
                        pending.addAll(0, held)
                    }
                    is AudioEvent.Progress -> {
                        arriving[event.file] = event.bytes
                        onBytes(arriving.values.sum())
                    }
                    is AudioEvent.Saved -> {
                        running.remove(event.file)
                        resumed -= event.file
                        arriving.remove(event.file)
                        failures.remove(event.file)
                        onSaved(event.bytes)
                        onBytes(arriving.values.sum())
                    }
                    is AudioEvent.Failed -> {
                        running.remove(event.file)
                        arriving.remove(event.file)
                        onBytes(arriving.values.sum())
                        val error = event.error
                        when {
                            error.isNoSpace() -> throw NoSpaceException()
                            // Resume data can be stale, or hold every byte of a file stopped just before it finished,
                            // which a host answers with 416. start() has dropped it, so the file starts over. A task
                            // from an earlier run may have gone on from resume data too, so a 416 gets one fresh try.
                            error is HttpStatusException &&
                                (resumed.remove(event.file) || (error.status == 416 && restarted.add(event.file))) ->
                                pending.addFirst(event.file)
                            error is HttpStatusException && error.status in 400..499 && error.status != 408 && error.status != 429 ->
                                throw error
                            // The system stopped it, as it does when the app is force-quit. It goes on from its resume data.
                            error is UrlSessionException && error.domain == NSURLErrorDomain && error.code == NSURLErrorCancelled ->
                                pending.addFirst(event.file)
                            !online.value -> later(event.file) { online.first { it } }
                            else -> {
                                val count = (failures[event.file] ?: 0) + 1
                                failures[event.file] = count
                                if (count >= 5) throw error
                                later(event.file) { delay(2_000L shl count) }
                            }
                        }
                    }
                }
            }
        } finally {
            listener = null
            mutableSettled.value = false
            running.forEach { (file, task) -> stop(file, task) }
            if (!wanted(directory)) forget(directory)
        }
    }

    private fun send(event: AudioEvent) {
        val listener = listener ?: return
        if (event is AudioEvent.OfTask) unprocessed++
        mutableSettled.value = false
        listener(event)
    }

    private fun start(file: AyahFile, url: String): NSURLSessionDownloadTask {
        val resume = resumeFile(file)
        val data = NSData.dataWithContentsOfFile(resume.toString())
        files.delete(resume, mustExist = false)
        val task = data?.let(session::downloadTaskWithResumeData) ?: session.downloadTaskWithRequest(
            NSMutableURLRequest(NSURL(string = url)).apply {
                // Compressed responses would make the byte offsets and lengths meaningless.
                setValue("identity", forHTTPHeaderField = "Accept-Encoding")
            }
        )
        task.taskDescription = file.description
        task.resume()
        return task
    }

    /** Stops [task], keeping what arrived for the next try while its reciter is still wanted. */
    private fun stop(file: AyahFile, task: NSURLSessionDownloadTask) {
        if (!wanted(file.directory)) {
            task.cancel()
            return
        }
        task.cancelByProducingResumeData { data ->
            if (data != null) dispatch_async(dispatch_get_main_queue()) { saveResumeData(file, data) }
        }
    }

    /** Drops the resume data of a reciter no longer downloaded. */
    private fun forget(directory: String) {
        files.deleteRecursively(resumeDirectory / directory, mustExist = false)
    }

    private fun resumeFile(file: AyahFile) =
        resumeDirectory / file.directory / OfflineStore.audioName(file.surah, file.ayah).replace(".mp3", ".resume")

    private fun saveResumeData(file: AyahFile, data: NSData) {
        if (!wanted(file.directory)) return
        val target = resumeFile(file)
        files.createDirectories(checkNotNull(target.parent))
        data.writeToFile(target.toString(), atomically = true)
    }

    private sealed interface Outcome {
        data class Saved(val bytes: Long) : Outcome
        data class Failed(val error: Exception) : Outcome
        data object Dropped : Outcome
    }

    private inner class Delegate : NSObject(), NSURLSessionDownloadDelegateProtocol {
        /** The file is deleted once this returns, so it moves now, on the main queue, before anything else runs. */
        override fun URLSession(session: NSURLSession, downloadTask: NSURLSessionDownloadTask, didFinishDownloadingToURL: NSURL) {
            val file = AyahFile.parse(downloadTask.taskDescription) ?: return
            val status = (downloadTask.response as? NSHTTPURLResponse)?.statusCode?.toInt()
            val location = didFinishDownloadingToURL.path?.toPath()
            outcomes[downloadTask.taskIdentifier] = when {
                status != null && status !in 200..299 -> Outcome.Failed(HttpStatusException(status))
                !wanted(file.directory) -> Outcome.Dropped
                location == null -> Outcome.Failed(IOException("No downloaded file"))
                else -> try {
                    Outcome.Saved(moveIntoStore(store, location, store.audioFile(file.directory, file.surah, file.ayah)))
                } catch (error: Exception) {
                    Outcome.Failed(error)
                }
            }
        }

        @ObjCSignatureOverride
        override fun URLSession(
            session: NSURLSession,
            downloadTask: NSURLSessionDownloadTask,
            didWriteData: Long,
            totalBytesWritten: Long,
            totalBytesExpectedToWrite: Long
        ) {
            val file = AyahFile.parse(downloadTask.taskDescription) ?: return
            send(AudioEvent.Progress(file, downloadTask.taskIdentifier, totalBytesWritten))
        }

        @ObjCSignatureOverride
        override fun URLSession(session: NSURLSession, task: NSURLSessionTask, didCompleteWithError: NSError?) {
            val file = AyahFile.parse(task.taskDescription) ?: return
            val id = task.taskIdentifier
            val outcome = outcomes.remove(id)
            (didCompleteWithError?.userInfo?.get(NSURLSessionDownloadTaskResumeData) as? NSData)?.let { saveResumeData(file, it) }
            send(
                when {
                    outcome is Outcome.Saved -> AudioEvent.Saved(file, id, outcome.bytes)
                    outcome is Outcome.Failed -> AudioEvent.Failed(file, id, outcome.error)
                    outcome == Outcome.Dropped -> return
                    didCompleteWithError != null -> AudioEvent.Failed(file, id, didCompleteWithError.toException())
                    else -> AudioEvent.Failed(file, id, IOException("No downloaded file"))
                }
            )
        }

        override fun URLSessionDidFinishEventsForBackgroundURLSession(session: NSURLSession) {
            onEventsFinished?.invoke()
        }
    }
}

/**
 * Moves a finished download from [location] to [target] in [store], replacing it in one step so a reader never
 * sees part of a file, and returns its size. Across volumes it is copied beside [target] first.
 */
internal fun moveIntoStore(store: OfflineStore, location: Path, target: Path): Long {
    val files = store.files
    files.createDirectories(checkNotNull(target.parent))
    try {
        files.atomicMove(location, target)
    } catch (_: IOException) {
        val partial = store.partialFile(target)
        try {
            files.copy(location, partial)
            files.atomicMove(partial, target)
        } finally {
            files.delete(partial, mustExist = false)
        }
        files.delete(location, mustExist = false)
    }
    return files.metadataOrNull(target)?.size ?: 0L
}

internal class NoSpaceException : IOException("No space left on device")

/** Whether this failure, or one that caused it, is the disk being full. */
internal fun Throwable.isNoSpace(): Boolean = generateSequence(this) { it.cause }.any { error ->
    error is NoSpaceException || (error is UrlSessionException && error.noSpace) ||
        "ENOSPC" in error.message.orEmpty() || "No space left" in error.message.orEmpty()
}

private fun NSError.toException(): UrlSessionException {
    val causes = generateSequence(this) { it.userInfo[NSUnderlyingErrorKey] as? NSError }.toList()
    val noSpace = causes.any { error ->
        (error.domain == NSPOSIXErrorDomain && error.code == ENOSPC.toLong()) ||
            (error.domain == NSCocoaErrorDomain && error.code == NSFileWriteOutOfSpaceError) ||
            (error.domain == NSURLErrorDomain && error.code == NSURLErrorCannotWriteToFile)
    }
    return UrlSessionException(domain.orEmpty(), code, localizedDescription, noSpace)
}
