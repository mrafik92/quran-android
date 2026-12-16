package io.github.mrafik92.quran

import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.StatFs
import androidx.annotation.OptIn
import androidx.core.content.ContextCompat
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import okio.Path.Companion.toOkioPath
import java.io.File

/** The offline files and the played-audio cache, one of each per process. */
@OptIn(markerClass = [UnstableApi::class])
internal object Offline {
    /** Ayat played online are kept up to this size, and the least recently played go first. */
    const val PlayedAudioLimit = 250_000_000L

    @Volatile private var store: OfflineStore? = null
    @Volatile private var playedAudio: SimpleCache? = null

    fun store(context: Context): OfflineStore = store ?: synchronized(this) {
        store ?: OfflineStore(File(context.applicationContext.noBackupFilesDir, "offline").toOkioPath()).also { store = it }
    }

    fun playedAudio(context: Context): SimpleCache = playedAudio ?: synchronized(this) {
        playedAudio ?: SimpleCache(
            store(context).audioCacheDirectory.toFile(), playedAudioEvictor(), StandaloneDatabaseProvider(context.applicationContext)
        ).also { playedAudio = it }
    }

    fun playedAudioEvictor() = LeastRecentlyUsedCacheEvictor(PlayedAudioLimit)

    /**
     * Where the player reads an ayah: the downloaded file when the reciter's ayah is on the device, otherwise
     * the reciter's audio host through the played-audio cache, which keeps what was heard for offline replay.
     */
    fun recitationSource(context: Context): DataSource.Factory {
        val app = context.applicationContext
        val network = CacheDataSource.Factory()
            .setCache(playedAudio(app))
            .setUpstreamDataSourceFactory(DefaultHttpDataSource.Factory())
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
        val store = store(app)
        return ResolvingDataSource.Factory(DefaultDataSource.Factory(app, network)) { spec ->
            store.downloadedAudio(spec.uri.toString())?.let { spec.withUri(Uri.fromFile(it.toFile())) } ?: spec
        }
    }

    /** The automatic saves: notes opened and ayat played online. Blocks, so call it off the main thread. */
    fun cacheBytes(context: Context): Long = store(context).textCacheBytes() + playedAudio(context).cacheSpace

    fun clearCache(context: Context) {
        store(context).clearTextCache()
        val cache = playedAudio(context)
        cache.keys.toList().forEach(cache::removeResource)
    }

    fun freeBytes(context: Context): Long = StatFs(context.noBackupFilesDir.path).availableBytes

    fun onMeteredNetwork(context: Context): Boolean =
        context.getSystemService(ConnectivityManager::class.java)?.isActiveNetworkMetered == true

    fun online(context: Context): Boolean {
        val connectivity = context.getSystemService(ConnectivityManager::class.java) ?: return false
        val network = connectivity.activeNetwork ?: return false
        return connectivity.getNetworkCapabilities(network)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
    }
}

/**
 * The download queue, shared by the Downloads screen, the download service and its notification. The queue and
 * the paused flag are saved, so downloads interrupted by the app being closed continue when it opens again.
 */
internal object DownloadQueue {
    private val mutable = MutableStateFlow(DownloadsState())
    val state: StateFlow<DownloadsState> = mutable
    @Volatile private var saved: SavedDownloadQueue? = null

    /** Loads the saved queue once per process, and with [start] picks up downloads left unfinished. */
    fun restore(context: Context, start: Boolean = true) {
        if (saved == null) synchronized(this) {
            if (saved == null) {
                val restored = SavedDownloadQueue(AndroidPreferences.named(context, "downloads"))
                val queue = restored.ids.mapNotNull(DownloadItem::parse).distinct()
                mutable.update { it.copy(queue = queue, paused = restored.paused) }
                saved = restored
            }
        }
        if (start) startIfNeeded(context)
    }

    fun download(context: Context, items: List<DownloadItem>) {
        restore(context, start = false)
        change { state ->
            state.copy(queue = (state.queue + items).distinct(), paused = false, failures = state.failures - items.toSet())
        }
        startIfNeeded(context)
    }

    fun cancel(context: Context, item: DownloadItem) {
        restore(context, start = false)
        change { it.copy(queue = it.queue - item, paused = it.paused && it.queue.size > 1, changes = it.changes + 1) }
    }

    fun cancelAll(context: Context) {
        restore(context, start = false)
        change { it.copy(queue = emptyList(), paused = false, changes = it.changes + 1) }
    }

    fun pause(context: Context) {
        restore(context, start = false)
        change { it.copy(paused = it.queue.isNotEmpty()) }
    }

    fun resume(context: Context) {
        restore(context, start = false)
        change { it.copy(paused = false) }
        startIfNeeded(context)
    }

    fun filesChanged() = mutable.update { it.copy(changes = it.changes + 1) }

    internal fun started(item: DownloadItem) = mutable.update { it.copy(active = item, progress = null) }

    internal fun progressed(item: DownloadItem, progress: DownloadProgress) =
        mutable.update { if (it.active == item) it.copy(progress = progress) else it }

    internal fun waiting(value: Boolean) = mutable.update { it.copy(waitingForNetwork = value) }

    internal fun stopped(item: DownloadItem) =
        mutable.update { if (it.active == item) it.copy(active = null, progress = null, waitingForNetwork = false) else it }

    internal fun finished(item: DownloadItem) = change { it.copy(queue = it.queue - item, changes = it.changes + 1) }

    internal fun failed(item: DownloadItem, noSpace: Boolean) = change {
        it.copy(queue = it.queue - item, failures = it.failures + (item to noSpace), changes = it.changes + 1)
    }

    private fun change(transform: (DownloadsState) -> DownloadsState) {
        mutable.update(transform)
        val current = mutable.value
        saved?.save(current.queue.map { it.id }, current.paused)
    }

    private fun startIfNeeded(context: Context) {
        val current = mutable.value
        if (current.queue.isEmpty() || current.paused) return
        try {
            ContextCompat.startForegroundService(context, Intent(context, DownloadService::class.java))
        } catch (_: IllegalStateException) {
            // Android refuses foreground services started from the background. The queue waits for the app.
        }
    }
}
