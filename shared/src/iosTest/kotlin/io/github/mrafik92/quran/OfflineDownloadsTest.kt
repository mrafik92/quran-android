package io.github.mrafik92.quran

import kotlinx.coroutines.test.runTest
import okio.IOException
import okio.Path.Companion.toPath
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * What a finished download leaves on the device is enough to study and play with no network: the networking here is
 * stubbed, and every read after the download fails as it would in airplane mode.
 */
class OfflineDownloadsTest {
    private val root = temporaryDirectory("downloads")
    private val store = OfflineStore(root / "offline")
    private val files = store.files
    private val surahs = loadSurahs(IosAssets(TestAssetsPath.toPath()))
    private val once = object : Retry {
        override suspend fun <T> run(block: suspend () -> T): T = block()
    }

    @AfterTest
    fun cleanUp() {
        files.deleteRecursively(root)
    }

    private fun notesOf(surah: Surah) = (1..surah.count).associateWith { StudyNote("تفسير ${surah.number}:$it", "") }

    private suspend fun offline(): Nothing = throw IOException("The Internet connection appears to be offline.")

    @Test
    fun aDownloadedEditionOpensWithoutNetwork() = runTest {
        val edition = Edition.MUYASSAR
        val reads = mutableListOf<Int>()
        val reports = mutableListOf<OfflineUsage>()
        downloadEditionFiles(
            store, edition, surahs, once,
            read = { surah -> reads += surah.number; notesOf(surah) },
            record = { EditionRecord(edition.provider.name, edition.version, null, 1L) }
        ) { reports += it }

        assertEquals((1..114).toList(), reads)
        assertEquals(OfflineState.Complete, store.textUsage(edition.key, surahs.size).state)
        assertEquals(114, reports.last().files)
        assertEquals(edition.version, store.editionRecord(edition.key)?.version)

        for (surah in listOf(surahs[0], surahs[1], surahs[8], surahs[113])) {
            val notes = store.readNotes(edition.key, surah.number, edition.provider.refreshAfter) { offline() }
            assertEquals(notesOf(surah), notes)
        }
        // The text cache stays empty: clearing it leaves the download alone.
        assertEquals(0L, store.textCacheBytes())
        store.clearTextCache()
        assertTrue(store.isFile(store.downloadedNotes(edition.key, 2)))
    }

    @Test
    fun anInterruptedEditionContinuesWithTheSurahsItLacks() = runTest {
        val edition = Edition.MUYASSAR
        var failAt = 3
        val failing = assertFailsWith<IOException> {
            downloadEditionFiles(
                store, edition, surahs, once,
                read = { surah -> if (surah.number == failAt) offline() else notesOf(surah) },
                record = { EditionRecord(edition.provider.name, edition.version, null, 1L) }
            ) {}
        }
        assertNotNull(failing)
        assertEquals(2, store.textUsage(edition.key, surahs.size).files)
        assertNull(store.editionRecord(edition.key))

        failAt = -1
        val reads = mutableListOf<Int>()
        downloadEditionFiles(
            store, edition, surahs, once,
            read = { surah -> reads += surah.number; notesOf(surah) },
            record = { EditionRecord(edition.provider.name, edition.version, null, 1L) }
        ) {}
        assertEquals((3..114).toList(), reads)
    }

    @Test
    fun aDownloadedAyahIsFoundByEitherHostsAddress() {
        val key = VerseKey(114, 6)
        val target = store.audioFile(Reciter.ALAFASY.directory, key.surah, key.ayah)
        val session = root / "session.tmp"
        files.write(session) { writeUtf8("ID3 mp3 bytes") }

        assertEquals(13L, moveIntoStore(store, session, target))
        assertFalse(files.exists(session))
        assertEquals(target, store.downloadedAudio(Reciter.ALAFASY.url(key)))
        assertEquals(target, store.downloadedAudio("https://everyayah.com/data/Alafasy_128kbps/114006.mp3"))
        assertNull(store.downloadedAudio(Reciter.HUSARY.url(key)))
        assertEquals(1, store.audioUsage(Reciter.ALAFASY.directory, 6236).files)

        // Deleting the reciter removes only its own files.
        val other = store.audioFile(Reciter.HUSARY.directory, 1, 1)
        files.write(root / "other.tmp") { writeUtf8("other") }
        moveIntoStore(store, root / "other.tmp", other)
        DownloadItem.Recitation(Reciter.ALAFASY).delete(store)
        assertNull(store.downloadedAudio(Reciter.ALAFASY.url(key)))
        assertTrue(store.isFile(other))
    }

    @Test
    fun aFullDiskIsToldApartFromOtherFailures() {
        assertTrue(NoSpaceException().isNoSpace())
        assertTrue(IOException("write failed", IOException("No space left on device")).isNoSpace())
        assertTrue(UrlSessionException("NSURLErrorDomain", -3003, "Cannot write", noSpace = true).isNoSpace())
        assertFalse(UrlSessionException("NSURLErrorDomain", -1009, "Offline", noSpace = false).isNoSpace())
        assertFalse(HttpStatusException(404).isNoSpace())
    }
}
