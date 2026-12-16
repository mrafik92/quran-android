package io.github.mrafik92.quran

import androidx.media3.datasource.cache.Cache
import androidx.media3.datasource.cache.CacheSpan
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import okio.Path.Companion.toOkioPath
import java.io.File
import java.lang.reflect.Proxy
import java.nio.file.Files

class DownloadPolicyTest {
    private val root: File = Files.createTempDirectory("downloads").toFile()
    private val store = OfflineStore(root.toOkioPath())

    @After
    fun cleanUp() {
        root.deleteRecursively()
    }

    @Test
    fun everyItemOnTheScreenHasAnEstimate() {
        Reciter.entries.forEach { assertNotNull(it.name, DownloadEstimates.of(DownloadItem.Recitation(it))) }
        Edition.entries.forEach { assertNotNull(it.name, DownloadEstimates.of(DownloadItem.Text(it))) }
        // All text together asks before downloading on mobile data; any single edition but Ibn Kathir doesn't.
        assertTrue(Edition.entries.sumOf { DownloadEstimates.of(DownloadItem.Text(it))!! } >= LargeDownloadBytes)
        assertTrue(DownloadEstimates.of(DownloadItem.Text(Edition.MUKHTASAR))!! < LargeDownloadBytes)
    }

    @Test
    fun savedQueueItemsReadBackAndRemovedOnesAreDropped() {
        val items = Reciter.entries.map(DownloadItem::Recitation) + Edition.entries.map(DownloadItem::Text)
        items.forEach { assertEquals(it, DownloadItem.parse(it.id)) }
        assertNull(DownloadItem.parse("reciter:NO_SUCH_RECITER"))
        assertNull(DownloadItem.parse("edition:"))
        assertNull(DownloadItem.parse("nonsense"))
    }

    @Test
    fun aReciterIsFetchedFromItsHostAndFoundThereOnceDownloaded() {
        val url = Reciter.ALAFASY.url(VerseKey(114, 6))
        assertEquals("https://mirrors.quranicaudio.com/everyayah/Alafasy_128kbps/114006.mp3", url)
        assertEquals("https://everyayah.com/data/Nasser_Alqatami_128kbps/001001.mp3", Reciter.QATAMI.url(VerseKey(1, 1)))
        val file = store.audioFile(Reciter.ALAFASY.directory, 114, 6).toFile()
        file.parentFile!!.mkdirs()
        file.writeBytes(ByteArray(5))
        assertEquals(file, store.downloadedAudio(url)?.toFile())
    }

    @Test
    fun playedAudioEvictsTheLeastRecentlyPlayedFirst() {
        val removed = mutableListOf<String>()
        val evictor = Offline.playedAudioEvictor()
        // Stands in for SimpleCache, which tells the evictor about each span it removes.
        val cache = Proxy.newProxyInstance(Cache::class.java.classLoader, arrayOf(Cache::class.java)) { proxy, method, args ->
            if (method.name == "removeSpan") {
                val span = args[0] as CacheSpan
                removed += span.key
                evictor.onSpanRemoved(proxy as Cache, span)
            }
            null
        } as Cache
        val ayah = Offline.PlayedAudioLimit / 4
        fun span(key: String, touched: Long) = CacheSpan(key, 0, ayah, touched, File(root, key))
        val first = span("1:1", 1)
        val second = span("1:2", 2)
        evictor.onSpanAdded(cache, first)
        evictor.onSpanAdded(cache, second)
        evictor.onSpanAdded(cache, span("1:3", 3))
        evictor.onSpanAdded(cache, span("1:4", 4))
        // 1:1 is played again, so 1:2 is now the oldest.
        val replayed = span("1:1", 5)
        evictor.onSpanTouched(cache, first, replayed)
        evictor.onSpanAdded(cache, span("1:5", 6))
        assertEquals(listOf("1:2"), removed)
    }
}
