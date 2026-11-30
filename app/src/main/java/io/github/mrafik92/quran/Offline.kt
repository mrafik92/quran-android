package io.github.mrafik92.quran

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.res.AssetManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.StatFs
import android.util.Xml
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
import org.xmlpull.v1.XmlPullParser
import java.io.ByteArrayInputStream
import java.io.Closeable
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URI

/** The offline files and the played-audio cache, one of each per process. */
@OptIn(markerClass = [UnstableApi::class])
internal object Offline {
    /** Ayat played online are kept up to this size, and the least recently played go first. */
    const val PlayedAudioLimit = 250_000_000L

    @Volatile private var store: OfflineStore? = null
    @Volatile private var playedAudio: SimpleCache? = null

    fun store(context: Context): OfflineStore = store ?: synchronized(this) {
        store ?: OfflineStore(File(context.applicationContext.noBackupFilesDir, "offline")).also { store = it }
    }

    fun playedAudio(context: Context): SimpleCache = playedAudio ?: synchronized(this) {
        playedAudio ?: SimpleCache(
            store(context).audioCacheDirectory, playedAudioEvictor(), StandaloneDatabaseProvider(context.applicationContext)
        ).also { playedAudio = it }
    }

    fun playedAudioEvictor() = LeastRecentlyUsedCacheEvictor(PlayedAudioLimit)

    /**
     * Where the player reads an ayah: the downloaded file when the reciter's ayah is on the device, otherwise
     * EveryAyah through the played-audio cache, which keeps what was heard for offline replay.
     */
    fun recitationSource(context: Context): DataSource.Factory {
        val app = context.applicationContext
        val network = CacheDataSource.Factory()
            .setCache(playedAudio(app))
            .setUpstreamDataSourceFactory(DefaultHttpDataSource.Factory())
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
        val store = store(app)
        return ResolvingDataSource.Factory(DefaultDataSource.Factory(app, network)) { spec ->
            store.downloadedAudio(spec.uri.toString())?.let { spec.withUri(Uri.fromFile(it)) } ?: spec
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

/** Something the Downloads screen can keep on the device. */
internal sealed interface DownloadItem {
    val id: String

    data class Recitation(val reciter: Reciter) : DownloadItem {
        override val id get() = "reciter:${reciter.name}"
    }

    data class Text(val edition: Edition) : DownloadItem {
        override val id get() = "edition:${edition.name}"
    }

    companion object {
        /** The item saved as [id], or null for one this build no longer offers, such as a removed reciter. */
        fun parse(id: String): DownloadItem? {
            val (kind, name) = id.split(':', limit = 2).takeIf { it.size == 2 } ?: return null
            return when (kind) {
                "reciter" -> Reciter.entries.firstOrNull { it.name == name }?.let(::Recitation)
                "edition" -> Edition.entries.firstOrNull { it.name == name }?.let(::Text)
                else -> null
            }
        }
    }
}

internal fun DownloadItem.usage(store: OfflineStore, surahs: List<Surah>): OfflineUsage = when (this) {
    is DownloadItem.Recitation -> store.audioUsage(reciter.directory, surahs.sumOf { it.count })
    is DownloadItem.Text -> store.textUsage(edition.key, surahs.size)
}

internal fun DownloadItem.delete(store: OfflineStore) = when (this) {
    is DownloadItem.Recitation -> store.deleteAudio(reciter.directory)
    is DownloadItem.Text -> store.deleteText(edition.key)
}

/**
 * Sizes measured from the providers, for the Downloads screen before anything is downloaded: EveryAyah's file
 * listing for each reciter's 6,236 ayat, and the stored notes of every surah for each edition. An item missing here
 * shows no estimate until it is on the device.
 */
internal object DownloadEstimates {
    private val recitations = mapOf(
        "Alafasy_128kbps" to 1_706_672_026L,
        "Husary_128kbps" to 2_471_643_510L,
        "Abdul_Basit_Murattal_192kbps" to 2_679_668_090L,
        "Minshawy_Murattal_128kbps" to 1_656_713_666L,
        "Abdurrahmaan_As-Sudais_192kbps" to 1_813_519_256L,
        "Saood_ash-Shuraym_128kbps" to 1_046_245_477L,
        "MaherAlMuaiqly128kbps" to 1_204_312_492L,
        "Yasser_Ad-Dussary_128kbps" to 1_495_802_496L,
        "Ahmed_ibn_Ali_al-Ajamy_128kbps_ketaballah.net" to 1_551_292_971L,
        "Nasser_Alqatami_128kbps" to 1_175_429_446L
    )
    private val editions = mapOf(
        "english_rwwad" to 1_161_024L,
        "english_saheeh" to 1_106_434L,
        "arabic_moyassar" to 2_585_293L,
        "arabic_mokhtasar" to 1_979_067L,
        "arabic_yaseer" to 2_987_630L,
        "arabic_nafahat" to 3_459_811L,
        "ar-tafsir-ibn-kathir" to 15_281_957L
    )

    fun of(item: DownloadItem): Long? = when (item) {
        is DownloadItem.Recitation -> recitations[item.reciter.directory]
        is DownloadItem.Text -> editions[item.edition.key]
    }
}

internal enum class DownloadWarning { MobileData, LowSpace }

/** A download this large asks first on mobile data. Text editions stay below it; "all text" and reciters don't. */
internal const val LargeDownloadBytes = 20L shl 20

/** Room kept free on the device beyond the download itself. */
internal const val SpareBytes = 100L shl 20

/** What to tell the reader before downloading [remaining] bytes, or nothing. An unknown size counts as large. */
internal fun downloadWarnings(remaining: Long?, freeBytes: Long, metered: Boolean): List<DownloadWarning> = buildList {
    if (metered && (remaining == null || remaining >= LargeDownloadBytes)) add(DownloadWarning.MobileData)
    if (freeBytes < (remaining ?: 0L) + SpareBytes) add(DownloadWarning.LowSpace)
}

internal data class DownloadProgress(val done: Int, val total: Int, val bytes: Long) {
    val fraction get() = if (total == 0) 0f else done.toFloat() / total
}

internal data class DownloadsState(
    /** Waiting downloads in order. The first one runs unless [paused]. */
    val queue: List<DownloadItem> = emptyList(),
    val paused: Boolean = false,
    /** The item the download service is working on, until its work has fully stopped. */
    val active: DownloadItem? = null,
    val progress: DownloadProgress? = null,
    val waitingForNetwork: Boolean = false,
    /** Items whose last download failed, and whether it failed for lack of space. */
    val failures: Map<DownloadItem, Boolean> = emptyMap(),
    /** Bumped whenever files on the device change, so the Downloads screen measures them again. */
    val changes: Int = 0
)

/**
 * The download queue, shared by the Downloads screen, the download service and its notification. The queue and
 * the paused flag are saved, so downloads interrupted by the app being closed continue when it opens again.
 */
internal object DownloadQueue {
    private val mutable = MutableStateFlow(DownloadsState())
    val state: StateFlow<DownloadsState> = mutable
    @Volatile private var preferences: SharedPreferences? = null

    /** Loads the saved queue once per process, and with [start] picks up downloads left unfinished. */
    fun restore(context: Context, start: Boolean = true) {
        if (preferences == null) synchronized(this) {
            if (preferences == null) {
                val saved = context.applicationContext.getSharedPreferences("downloads", Context.MODE_PRIVATE)
                val queue = saved.getString("queue", null).orEmpty().split(',').mapNotNull(DownloadItem::parse).distinct()
                mutable.update { it.copy(queue = queue, paused = saved.getBoolean("paused", false)) }
                preferences = saved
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
        preferences?.edit()
            ?.putString("queue", current.queue.joinToString(",") { it.id })
            ?.putBoolean("paused", current.paused)
            ?.apply()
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

/**
 * A response body for [fetchToFile]: its status, the length of this response, and the whole file's length when the
 * server names it in `Content-Range`.
 */
internal class HttpBody(
    val status: Int,
    val length: Long?,
    val stream: InputStream,
    val fileLength: Long? = null,
    private val onClose: () -> Unit = {}
) : Closeable {
    override fun close() {
        try {
            stream.close()
        } finally {
            onClose()
        }
    }
}

internal class HttpStatusException(val status: Int) : IOException("HTTP $status")

/**
 * Downloads one file into its partial file and moves it into place once complete. Bytes already in the partial file
 * from an interrupted attempt are asked for again only if the server can't continue from them. [open] receives the
 * offset to ask for, and [onBytes] each chunk's size, and may throw to stop.
 */
internal fun fetchToFile(store: OfflineStore, target: File, open: (Long) -> HttpBody, onBytes: (Int) -> Unit = {}) {
    val partial = store.partialFile(target)
    checkNotNull(target.parentFile).mkdirs()
    val offset = if (partial.isFile) partial.length() else 0L
    open(offset).use { body ->
        val append = when (body.status) {
            206 -> offset > 0
            200 -> false
            416 -> {
                // Stopped after the last byte but before the move, the partial file is the whole file. Otherwise
                // the server can't continue from these bytes, so they don't belong to its file. Start again.
                if (offset > 0 && body.fileLength == offset) null
                else {
                    partial.delete()
                    throw IOException("Range not satisfiable")
                }
            }
            else -> throw HttpStatusException(body.status)
        }
        if (append == null) return@use
        var written = 0L
        FileOutputStream(partial, append).use { output ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val count = body.stream.read(buffer)
                if (count < 0) break
                output.write(buffer, 0, count)
                written += count
                onBytes(count)
            }
            output.fd.sync()
        }
        if (body.length != null && written != body.length) throw IOException("Incomplete download")
    }
    if (!partial.renameTo(target)) throw IOException("Can't move $partial into place")
}

/** Opens [url] for [fetchToFile], asking for the bytes from [offset] on. */
internal fun openRange(url: String, offset: Long): HttpBody {
    val connection = URI(url).toURL().openConnection() as HttpURLConnection
    connection.connectTimeout = 15_000
    connection.readTimeout = 20_000
    // Compressed responses would make the byte offsets and lengths meaningless.
    connection.setRequestProperty("Accept-Encoding", "identity")
    if (offset > 0) connection.setRequestProperty("Range", "bytes=$offset-")
    return try {
        val status = connection.responseCode
        val length = connection.getHeaderField("Content-Length")?.toLongOrNull()
        val fileLength = connection.getHeaderField("Content-Range")?.substringAfterLast('/')?.toLongOrNull()
        val stream = if (status in 200..299) connection.inputStream else ByteArrayInputStream(ByteArray(0))
        HttpBody(status, length, stream, fileLength) { connection.disconnect() }
    } catch (error: IOException) {
        connection.disconnect()
        throw error
    }
}

/** Downloads text from [url]. */
internal fun fetchText(url: String): String {
    val connection = URI(url).toURL().openConnection() as HttpURLConnection
    connection.connectTimeout = 10_000
    connection.readTimeout = 10_000
    return try {
        connection.inputStream.bufferedReader().use { it.readText() }
    } finally {
        connection.disconnect()
    }
}

/** Each surah's number and ayah count, without loading the whole Quran text. */
internal fun readSurahs(assets: AssetManager): List<Surah> = assets.open("quran-data.xml").use { input ->
    val xml = Xml.newPullParser()
    xml.setInput(input, "UTF-8")
    buildList {
        while (xml.next() != XmlPullParser.END_DOCUMENT) {
            if (xml.eventType != XmlPullParser.START_TAG || xml.name != "sura") continue
            val number = xml.getAttributeValue(null, "index").toInt()
            add(Surah(number, SurahTransliterations[number - 1], xml.getAttributeValue(null, "name"), xml.getAttributeValue(null, "ayas").toInt()))
        }
    }.also { check(it.size == 114) }
}
