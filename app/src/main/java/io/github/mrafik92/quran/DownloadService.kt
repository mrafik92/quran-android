package io.github.mrafik92.quran

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.os.Build
import android.os.IBinder
import androidx.annotation.StringRes
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.IOException
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * Runs the download queue in the foreground, with its progress in a notification that can pause, resume and
 * cancel it. Each file is written beside its final name and moved into place once complete, so stopping at any
 * point, including the process being killed, loses at most the bytes in flight.
 */
class DownloadService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var working: DownloadItem? = null
    private var job: Job? = null
    private var stopping = false
    private var started = false
    private var lastStart = 0
    private lateinit var arabic: Context

    override fun onBind(intent: Intent?): IBinder? = null

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(newBase)
        arabic = newBase.createConfigurationContext(Configuration().apply { setLocale(Locale.forLanguageTag("ar")) })
    }

    override fun onCreate() {
        super.onCreate()
        DownloadQueue.restore(this, start = false)
        createChannel(this)
        promote()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        lastStart = startId
        promote()
        if (intent?.action == ActionResume) DownloadQueue.resume(this)
        if (!started) {
            started = true
            scope.launch {
                DownloadQueue.state.map { state -> state.queue.firstOrNull().takeUnless { state.paused } }
                    .distinctUntilChanged()
                    .collect(::work)
            }
            // Progress moves many times a second. The notification shows it once a second.
            scope.launch {
                while (true) {
                    delay(1_000)
                    if (!stopping) notifyIfAllowed(NotificationId, progressNotification(DownloadQueue.state.value))
                }
            }
        }
        // Android 15 limits how long a data sync may run. The queue is kept and continues when the app opens.
        return START_NOT_STICKY
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        stopSelf()
    }

    override fun onDestroy() {
        scope.cancel()
        working?.let(DownloadQueue::stopped)
        super.onDestroy()
    }

    private fun promote() {
        NotificationManagerCompat.from(this).cancel(PausedId)
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0
        ServiceCompat.startForeground(this, NotificationId, progressNotification(DownloadQueue.state.value), type)
    }

    private fun work(next: DownloadItem?) {
        val previous = job
        working = next
        if (next == null) {
            previous?.cancel()
            scope.launch {
                previous?.join()
                finish()
            }
            return
        }
        stopping = false
        job = scope.launch {
            previous?.cancelAndJoin()
            DownloadQueue.started(next)
            try {
                withContext(Dispatchers.IO) {
                    when (next) {
                        is DownloadItem.Recitation -> downloadRecitation(next)
                        is DownloadItem.Text -> downloadEdition(next)
                    }
                }
                DownloadQueue.finished(next)
                notifyOutcome(next, failure = null)
            } catch (error: CancellationException) {
                throw error
            } catch (_: NoSpaceException) {
                DownloadQueue.failed(next, noSpace = true)
                notifyOutcome(next, failure = R.string.download_no_space)
            } catch (_: Exception) {
                DownloadQueue.failed(next, noSpace = false)
                notifyOutcome(next, failure = R.string.download_failed_detail)
            } finally {
                DownloadQueue.stopped(next)
            }
        }
    }

    /** Leaves the foreground once nothing is left to do. A paused queue keeps a notification that resumes it. */
    private fun finish() {
        if (working != null) return
        stopping = true
        val state = DownloadQueue.state.value
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        // Its own notification: Android may keep showing a detached foreground notification instead of an update.
        if (state.paused && state.queue.isNotEmpty()) notifyIfAllowed(PausedId, pausedNotification(state))
        // A download added since the last start keeps the service running.
        stopSelf(lastStart)
    }

    private suspend fun downloadRecitation(item: DownloadItem.Recitation) = coroutineScope {
        val store = Offline.store(this@DownloadService)
        val reciter = item.reciter
        val keys = readSurahs(assets).flatMap { surah -> (1..surah.count).map { VerseKey(surah.number, it) } }
        val usage = store.audioUsage(reciter.directory, keys.size)
        val done = AtomicInteger(usage.files)
        val bytes = AtomicLong(usage.bytes)
        fun report() = DownloadQueue.progressed(item, DownloadProgress(done.get(), keys.size, bytes.get()))
        report()
        val missing = Channel<VerseKey>(Channel.UNLIMITED)
        keys.filterNot { store.audioFile(reciter.directory, it.surah, it.ayah).isFile }.forEach { missing.trySend(it) }
        missing.close()
        val job = coroutineContext.job
        // A few ayat at a time: each file is small, so one connection would spend most of its time waiting.
        repeat(4) {
            launch(Dispatchers.IO) {
                for (key in missing) {
                    val file = store.audioFile(reciter.directory, key.surah, key.ayah)
                    retrying {
                        fetchToFile(store, file, { offset -> openRange(reciter.url(key), offset) }) { count ->
                            job.ensureActive()
                            bytes.addAndGet(count.toLong())
                        }
                    }
                    done.incrementAndGet()
                    report()
                }
            }
        }
    }

    private suspend fun downloadEdition(item: DownloadItem.Text) {
        val store = Offline.store(this)
        val edition = item.edition
        val surahs = readSurahs(assets)
        fun report() {
            val usage = store.textUsage(edition.key, surahs.size)
            DownloadQueue.progressed(item, DownloadProgress(usage.files, surahs.size, usage.bytes))
        }
        report()
        val record = retrying { editionRecord(edition) }
        for (surah in surahs) {
            if (store.downloadedNotes(edition.key, surah.number).isFile) continue
            val notes = retrying { edition.read(surah) }
            retrying { store.saveDownloadedNotes(edition.key, surah.number, notes) }
            report()
        }
        store.writeEditionRecord(edition.key, record)
    }

    /** The version of [edition] being downloaded, as its provider publishes it. */
    private fun editionRecord(edition: Edition): EditionRecord {
        val now = System.currentTimeMillis()
        if (edition.provider == EditionProvider.QuranCom) return EditionRecord(edition.provider.name, "", null, now)
        // QuranEnc lists the translations with their versions. The Arabic tafseers are not in that list, so they
        // record the version the app credits.
        val list = JSONObject(fetchText("https://quranenc.com/api/v1/translations/list")).getJSONArray("translations")
        for (index in 0 until list.length()) {
            val entry = list.getJSONObject(index)
            if (entry.optString("key") == edition.key) {
                val update = entry.optLong("last_update", 0L).takeIf { it > 0 }
                return EditionRecord(edition.provider.name, entry.optString("version", edition.version), update, now)
            }
        }
        return EditionRecord(edition.provider.name, edition.version, null, now)
    }

    /**
     * Runs [block] until it succeeds. Without a connection it waits for one, however long that takes. Other
     * failures are tried a few more times, further apart each time, before the download is given up.
     */
    private suspend fun <T> retrying(block: () -> T): T {
        var failures = 0
        while (true) {
            currentCoroutineContext().ensureActive()
            try {
                return block()
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                if (error is IOException && error.isNoSpace()) throw NoSpaceException()
                if (error is HttpStatusException && error.status in 400..499 && error.status != 408 && error.status != 429) throw error
                if (!Offline.online(this)) {
                    DownloadQueue.waiting(true)
                    while (!Offline.online(this)) delay(3_000)
                    DownloadQueue.waiting(false)
                    continue
                }
                if (++failures >= 5) throw error
                delay(2_000L shl failures)
            }
        }
    }

    private fun itemLabel(item: DownloadItem) = arabic.getString(
        when (item) {
            is DownloadItem.Recitation -> item.reciter.label
            is DownloadItem.Text -> item.edition.label
        }
    )

    private fun progressNotification(state: DownloadsState): Notification {
        val item = state.active ?: state.queue.firstOrNull()
        val progress = state.progress
        val builder = NotificationCompat.Builder(this, ChannelId)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setContentIntent(openApp())
            .setContentTitle(item?.let { arabic.getString(R.string.download_notification_title, itemLabel(it)) }
                ?: arabic.getString(R.string.downloads))
            .addAction(0, arabic.getString(R.string.download_pause), action(ActionPause))
            .addAction(0, arabic.getString(R.string.download_cancel_all), action(ActionCancel))
        val waiting = state.queue.size - 1
        val detail = when {
            state.waitingForNetwork -> arabic.getString(R.string.download_waiting_network)
            progress != null -> arabic.getString(
                R.string.download_notification_progress, percent(progress.fraction),
                formatBytes(arabic, progress.bytes)
            )
            else -> null
        }
        builder.setContentText(detail)
        if (waiting > 0) builder.setSubText(arabic.getString(R.string.download_queued_count, arabicNumber(waiting)))
        if (progress != null) builder.setProgress(1000, (progress.fraction * 1000).toInt(), false)
        else builder.setProgress(0, 0, true)
        return builder.build()
    }

    private fun pausedNotification(state: DownloadsState): Notification =
        NotificationCompat.Builder(this, ChannelId)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setSilent(true)
            .setContentIntent(openApp())
            .setContentTitle(arabic.getString(R.string.downloads_paused))
            .setContentText(state.queue.firstOrNull()?.let(::itemLabel))
            .addAction(0, arabic.getString(R.string.download_resume), resumeIntent())
            .addAction(0, arabic.getString(R.string.download_cancel_all), action(ActionCancel))
            .build()

    private fun notifyOutcome(item: DownloadItem, @StringRes failure: Int?) {
        val notification = NotificationCompat.Builder(this, ChannelId)
            .setSmallIcon(if (failure == null) android.R.drawable.stat_sys_download_done else android.R.drawable.stat_notify_error)
            .setAutoCancel(true)
            .setSilent(true)
            .setContentIntent(openApp())
            .setContentTitle(arabic.getString(if (failure == null) R.string.download_complete else R.string.download_failed, itemLabel(item)))
            .setContentText(failure?.let(arabic::getString))
            .build()
        notifyIfAllowed(OutcomeId + item.id.hashCode(), notification)
    }

    private fun openApp(): PendingIntent = PendingIntent.getActivity(
        this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )

    private fun action(name: String): PendingIntent = PendingIntent.getBroadcast(
        this, name.hashCode(), Intent(this, DownloadActionReceiver::class.java).setAction(name),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )

    private fun resumeIntent(): PendingIntent {
        val intent = Intent(this, DownloadService::class.java).setAction(ActionResume)
        val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) PendingIntent.getForegroundService(this, 1, intent, flags)
        else PendingIntent.getService(this, 1, intent, flags)
    }

    internal companion object {
        const val ChannelId = "downloads"
        const val NotificationId = 7_001
        const val PausedId = 7_002
        const val OutcomeId = 7_100
        const val ActionPause = "io.github.mrafik92.quran.download.PAUSE"
        const val ActionResume = "io.github.mrafik92.quran.download.RESUME"
        const val ActionCancel = "io.github.mrafik92.quran.download.CANCEL"

        fun createChannel(context: Context) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
            val arabic = context.createConfigurationContext(Configuration().apply { setLocale(Locale.forLanguageTag("ar")) })
            val channel = NotificationChannel(ChannelId, arabic.getString(R.string.downloads), NotificationManager.IMPORTANCE_LOW)
            context.getSystemService(NotificationManager::class.java)?.createNotificationChannel(channel)
        }
    }
}

/** Pause and Cancel from the download notification, which work whether or not the service is still running. */
class DownloadActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            DownloadService.ActionPause -> DownloadQueue.pause(context)
            DownloadService.ActionCancel -> {
                DownloadQueue.cancelAll(context)
                NotificationManagerCompat.from(context).cancel(DownloadService.PausedId)
            }
        }
    }
}

private class NoSpaceException : IOException("No space left on device")

private fun IOException.isNoSpace(): Boolean =
    generateSequence<Throwable>(this) { it.cause }.any { "ENOSPC" in it.message.orEmpty() || "No space left" in it.message.orEmpty() }

/** Without notification permission a download still runs; it just isn't shown in the shade. */
private fun Context.notifyIfAllowed(id: Int, notification: Notification) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
        ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
    ) return
    NotificationManagerCompat.from(this).notify(id, notification)
}

internal fun percent(fraction: Float): String =
    java.text.NumberFormat.getPercentInstance(Locale.forLanguageTag("ar")).format(fraction.coerceIn(0f, 1f).toDouble())

internal fun formatBytes(context: Context, bytes: Long): String = android.text.format.Formatter.formatShortFileSize(context, bytes)
