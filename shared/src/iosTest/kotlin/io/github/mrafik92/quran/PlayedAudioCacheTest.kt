package io.github.mrafik92.quran

import kotlinx.coroutines.test.runTest
import okio.Path
import okio.Path.Companion.toPath
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PlayedAudioCacheTest {
    private val root = temporaryDirectory("played-audio")
    private val files = SystemFiles
    private val fetched = mutableListOf<String>()
    private var clock = 1_000L
    private val times = mutableMapOf<Path, Long>()

    /** A cache whose "last played" times come from [clock], since file times only have the system's resolution. */
    private fun cache(limit: Long, fail: Boolean = false) = PlayedAudioCache(
        directory = root,
        limit = limit,
        files = files,
        touch = { times[it] = clock++ },
        download = { url, target, _ ->
            if (fail) throw okio.IOException("offline")
            fetched += url
            files.createDirectories(target.parent!!)
            files.write(target) { write(ByteArray(100)) }
        },
        lastPlayed = { times[it] ?: 0L }
    )

    @AfterTest
    fun cleanUp() {
        files.deleteRecursively(root)
    }

    @Test
    fun evictsTheLeastRecentlyPlayedUntilWithinTheLimit() {
        val entries = listOf(
            CachedAudio("a".toPath(), 100, lastPlayed = 3),
            CachedAudio("b".toPath(), 100, lastPlayed = 1),
            CachedAudio("c".toPath(), 100, lastPlayed = 2)
        )
        assertEquals(listOf("b".toPath()), audioEvictions(entries, limit = 200))
        assertEquals(listOf("b".toPath(), "c".toPath()), audioEvictions(entries, limit = 150))
        assertEquals(emptyList(), audioEvictions(entries, limit = 300))
    }

    @Test
    fun keepsTheAyatInUseEvenOverTheLimit() {
        val entries = listOf(CachedAudio("a".toPath(), 100, 1), CachedAudio("b".toPath(), 100, 2))
        assertEquals(listOf("b".toPath()), audioEvictions(entries, limit = 100, keep = setOf("a".toPath())))
        assertEquals(emptyList(), audioEvictions(entries, limit = 0, keep = setOf("a".toPath(), "b".toPath())))
    }

    @Test
    fun fetchesAnAyahOnceAndKeepsItUnderTheReciter() = runTest {
        val cache = cache(limit = 1_000)
        val key = VerseKey(2, 3)
        assertNull(cache.cached(Reciter.ALAFASY, key))
        val file = cache.fetch(Reciter.ALAFASY, key)
        assertEquals(root / "Alafasy_128kbps" / "002003.mp3", file)
        assertEquals(file, cache.cached(Reciter.ALAFASY, key))
        cache.fetch(Reciter.ALAFASY, key)
        assertEquals(listOf(Reciter.ALAFASY.url(key)), fetched)
        assertTrue(cache.contains(file))
        assertEquals(100L, cache.bytes())
    }

    @Test
    fun aFailedFetchLeavesNothingCached() = runTest {
        val cache = cache(limit = 1_000, fail = true)
        assertFailsWith<okio.IOException> { cache.fetch(Reciter.HUSARY, VerseKey(1, 1)) }
        assertNull(cache.cached(Reciter.HUSARY, VerseKey(1, 1)))
    }

    @Test
    fun trimmingRemovesTheAyatPlayedLongestAgo() = runTest {
        val cache = cache(limit = 250)
        val first = cache.fetch(Reciter.ALAFASY, VerseKey(2, 3))
        val second = cache.fetch(Reciter.ALAFASY, VerseKey(2, 4))
        val third = cache.fetch(Reciter.HUSARY, VerseKey(2, 3))
        cache.played(second)
        cache.played(third)
        // Played again, the first ayah becomes the most recent.
        cache.played(first)
        cache.trim()
        assertFalse(files.exists(second))
        assertTrue(files.exists(first))
        assertTrue(files.exists(third))
        assertEquals(200L, cache.bytes())
    }

    @Test
    fun trimmingSparesTheAyatInUse() = runTest {
        val cache = cache(limit = 100)
        val first = cache.fetch(Reciter.ALAFASY, VerseKey(2, 3))
        val second = cache.fetch(Reciter.ALAFASY, VerseKey(2, 4))
        cache.played(first)
        cache.played(second)
        cache.trim(keep = setOf(first))
        assertTrue(files.exists(first))
        assertFalse(files.exists(second))
    }

    @Test
    fun aDownloadIsNeitherTouchedNorCounted() {
        val cache = cache(limit = 100)
        val download = OfflineStore(root.parent!! / "elsewhere").audioFile("Alafasy_128kbps", 2, 3)
        assertFalse(cache.contains(download))
        cache.played(download)
        assertTrue(times.isEmpty())
    }

    @Test
    fun clearingEmptiesTheCache() = runTest {
        val cache = cache(limit = 1_000)
        cache.fetch(Reciter.ALAFASY, VerseKey(2, 3))
        cache.clear()
        assertEquals(0L, cache.bytes())
        assertNull(cache.cached(Reciter.ALAFASY, VerseKey(2, 3)))
    }

    @Test
    fun theRealTouchMovesAFilesTimeForward() {
        val file = root / "touched.mp3"
        files.write(file) { write(ByteArray(1)) }
        val before = checkNotNull(files.metadata(file).lastModifiedAtMillis)
        platform.posix.sleep(1u)
        touchFile(file)
        assertTrue(checkNotNull(files.metadata(file).lastModifiedAtMillis) > before)
    }
}
