package io.github.mrafik92.quran

import androidx.media3.datasource.cache.Cache
import androidx.media3.datasource.cache.CacheSpan
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.lang.reflect.Proxy
import java.nio.file.Files

class DownloadPolicyTest {
    private val root: File = Files.createTempDirectory("downloads").toFile()
    private val store = OfflineStore(root)

    @After
    fun cleanUp() {
        root.deleteRecursively()
    }

    @Test
    fun mobileDataWarnsOnlyForLargeDownloads() {
        val free = 10L shl 30
        assertEquals(emptyList<DownloadWarning>(), downloadWarnings(3L shl 20, free, metered = true))
        assertEquals(listOf(DownloadWarning.MobileData), downloadWarnings(1_706_672_026L, free, metered = true))
        assertEquals(listOf(DownloadWarning.MobileData), downloadWarnings(null, free, metered = true))
        assertEquals(emptyList<DownloadWarning>(), downloadWarnings(1_706_672_026L, free, metered = false))
    }

    @Test
    fun lowSpaceWarnsWhenTheDownloadWouldNotLeaveRoom() {
        assertEquals(listOf(DownloadWarning.LowSpace), downloadWarnings(1L shl 30, 1L shl 30, metered = false))
        assertEquals(
            listOf(DownloadWarning.MobileData, DownloadWarning.LowSpace),
            downloadWarnings(1L shl 30, 512L shl 20, metered = true)
        )
        assertEquals(listOf(DownloadWarning.LowSpace), downloadWarnings(1L shl 20, 50L shl 20, metered = false))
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
    fun anInterruptedFileContinuesFromItsPartialBytes() {
        val content = ByteArray(1000) { it.toByte() }
        val target = store.audioFile("Alafasy_128kbps", 2, 286)
        target.parentFile!!.mkdirs()
        store.partialFile(target).writeBytes(content.copyOf(400))
        val offsets = mutableListOf<Long>()
        fetchToFile(store, target, { offset ->
            offsets += offset
            HttpBody(206, content.size - offset, ByteArrayInputStream(content, offset.toInt(), content.size))
        })
        assertEquals(listOf(400L), offsets)
        assertArrayEquals(content, target.readBytes())
        assertFalse(store.partialFile(target).exists())
    }

    @Test
    fun aServerThatIgnoresTheRangeReplacesThePartialFile() {
        val content = ByteArray(300) { (it * 7).toByte() }
        val target = store.audioFile("Alafasy_128kbps", 1, 1)
        target.parentFile!!.mkdirs()
        store.partialFile(target).writeBytes(ByteArray(120) { 9 })
        fetchToFile(store, target, { HttpBody(200, content.size.toLong(), ByteArrayInputStream(content)) })
        assertArrayEquals(content, target.readBytes())
    }

    @Test
    fun aDroppedConnectionKeepsWhatArrivedForTheNextAttempt() {
        val content = ByteArray(500) { it.toByte() }
        val target = store.audioFile("Alafasy_128kbps", 1, 7)
        val dropping = object : java.io.InputStream() {
            var position = 0
            override fun read(): Int = if (position < 200) content[position++].toInt() and 0xff else throw IOException("reset")
            override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                if (position >= 200) throw IOException("reset")
                val count = minOf(length, 200 - position)
                System.arraycopy(content, position, buffer, offset, count)
                position += count
                return count
            }
        }
        try {
            fetchToFile(store, target, { HttpBody(200, content.size.toLong(), dropping) })
            fail("The dropped connection should fail this attempt")
        } catch (_: IOException) {
        }
        assertFalse(target.exists())
        assertEquals(200L, store.partialFile(target).length())
        fetchToFile(store, target, { offset ->
            assertEquals(200L, offset)
            HttpBody(206, content.size - offset, ByteArrayInputStream(content, offset.toInt(), content.size))
        })
        assertArrayEquals(content, target.readBytes())
    }

    @Test
    fun aPartialFileStoppedJustBeforeItsMoveIsKept() {
        val content = ByteArray(256) { it.toByte() }
        val target = store.audioFile("Alafasy_128kbps", 10, 95)
        target.parentFile!!.mkdirs()
        store.partialFile(target).writeBytes(content)
        fetchToFile(store, target, { offset ->
            assertEquals(256L, offset)
            HttpBody(416, 0, ByteArrayInputStream(ByteArray(0)), fileLength = 256)
        })
        assertArrayEquals(content, target.readBytes())
    }

    @Test
    fun aPartialFileTheServerDoesNotRecognizeStartsAgain() {
        val target = store.audioFile("Alafasy_128kbps", 10, 96)
        target.parentFile!!.mkdirs()
        store.partialFile(target).writeBytes(ByteArray(300))
        try {
            fetchToFile(store, target, { HttpBody(416, 0, ByteArrayInputStream(ByteArray(0)), fileLength = 256) })
            fail("A partial file longer than the server's should be dropped")
        } catch (_: IOException) {
        }
        assertFalse(store.partialFile(target).exists())
        assertFalse(target.exists())
    }

    @Test
    fun aShortResponseIsNotTakenAsComplete() {
        val target = store.audioFile("Alafasy_128kbps", 1, 2)
        try {
            fetchToFile(store, target, { HttpBody(200, 100, ByteArrayInputStream(ByteArray(60))) })
            fail("A short body should fail")
        } catch (_: IOException) {
        }
        assertFalse(target.exists())
    }

    @Test
    fun anErrorStatusFailsWithoutWritingTheFile() {
        val target = store.audioFile("Alafasy_128kbps", 1, 3)
        try {
            fetchToFile(store, target, { HttpBody(404, null, ByteArrayInputStream(ByteArray(0))) })
            fail("404 should fail")
        } catch (error: HttpStatusException) {
            assertEquals(404, error.status)
        }
        assertFalse(target.exists())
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
