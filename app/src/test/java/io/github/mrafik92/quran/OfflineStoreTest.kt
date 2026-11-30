package io.github.mrafik92.quran

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.nio.file.Files

class OfflineStoreTest {
    private val root: File = Files.createTempDirectory("offline").toFile()
    private val store = OfflineStore(root)

    @After
    fun cleanUp() {
        root.deleteRecursively()
    }

    private fun roundTrip(notes: Map<Int, StudyNote>): Map<Int, StudyNote> {
        val bytes = ByteArrayOutputStream().also { writeNotes(notes, it) }.toByteArray()
        return readNotes(ByteArrayInputStream(bytes))
    }

    @Test
    fun notesKeepWordingFootnotesAndGapsExactly() {
        val notes = mapOf(
            1 to StudyNote("الحمد لله\n\nرب العالمين", ""),
            2 to StudyNote("Those who believe in the unseen,[1]", "[1] That is, what is hidden from the senses."),
            3 to StudyNote("Those who believe in the unseen,[1]", "[1] That is, what is hidden from the senses."),
            // Quran.com leaves out ayat its tafsir never explains on their own, so 4 has no entry.
            5 to StudyNote("  spacing \t kept  ", "‏")
        )
        val read = roundTrip(notes)
        assertEquals(notes, read)
        assertEquals(sharedNoteRanges(notes), sharedNoteRanges(read))
        assertFalse(4 in read)
    }

    @Test
    fun notesLongerThanSixtyFourKilobytesSurvive() {
        val long = "ابن كثير ".repeat(20_000)
        assertEquals(mapOf(255 to StudyNote(long, "")), roundTrip(mapOf(255 to StudyNote(long, ""))))
    }

    @Test(expected = IOException::class)
    fun truncatedNotesAreRejected() {
        val bytes = ByteArrayOutputStream().also { writeNotes(mapOf(1 to StudyNote("نص", "")), it) }.toByteArray()
        readNotes(ByteArrayInputStream(bytes.copyOf(bytes.size - 1)))
    }

    @Test
    fun notesReadOnlineAreSavedToTheCacheAndReadFromItAfterwards() {
        var fetches = 0
        val online = mapOf(1 to StudyNote("first", "note"))
        assertEquals(online, store.readNotes("arabic_mokhtasar", 2) { fetches++; online })
        assertEquals(online, store.readNotes("arabic_mokhtasar", 2) { fetches++; error("offline") })
        assertEquals(1, fetches)
        // A save from reading is not a download.
        assertEquals(OfflineState.None, store.textUsage("arabic_mokhtasar", 114).state)
        assertTrue(store.textCacheBytes() > 0)
    }

    @Test
    fun aSavedCopyPastItsLimitIsReadAgainAndReplacedWhereItWas() {
        val week = 7 * 24 * 60 * 60 * 1000L
        val later = System.currentTimeMillis() + 2 * week
        store.readNotes("ar-tafsir-ibn-kathir", 86) { mapOf(1 to StudyNote("cached", "")) }
        store.saveDownloadedNotes("ar-tafsir-ibn-kathir", 87, mapOf(1 to StudyNote("downloaded", "")))

        // Within the week nothing is fetched.
        assertEquals("cached", store.readNotes("ar-tafsir-ibn-kathir", 86, week) { error("offline") }.getValue(1).text)
        // After it, both the cached surah and the downloaded one are replaced.
        val fresh = mapOf(1 to StudyNote("fresh", ""))
        assertEquals(fresh, store.readNotes("ar-tafsir-ibn-kathir", 86, week, later) { fresh })
        assertEquals(fresh, store.readNotes("ar-tafsir-ibn-kathir", 87, week, later) { fresh })
        assertEquals(fresh, store.readNotes("ar-tafsir-ibn-kathir", 86, week) { error("offline") })
        // The download is still a download.
        assertEquals(fresh, store.downloadedNotes("ar-tafsir-ibn-kathir", 87).inputStream().use(::readNotes))
        assertEquals(1, store.textUsage("ar-tafsir-ibn-kathir", 114).files)
    }

    @Test
    fun aSavedCopyPastItsLimitStillShowsWhenItCannotBeReadAgain() {
        val week = 7 * 24 * 60 * 60 * 1000L
        val later = System.currentTimeMillis() + 2 * week
        store.saveDownloadedNotes("ar-tafsir-ibn-kathir", 1, mapOf(1 to StudyNote("downloaded", "")))
        val shown = store.readNotes("ar-tafsir-ibn-kathir", 1, week, later) { throw java.io.IOException("offline") }
        assertEquals("downloaded", shown.getValue(1).text)
    }

    @Test
    fun aCopyWithNoLimitIsNeverReadAgain() {
        val later = System.currentTimeMillis() + 365L * 24 * 60 * 60 * 1000
        store.readNotes("arabic_moyassar", 1) { mapOf(1 to StudyNote("cached", "")) }
        assertEquals("cached", store.readNotes("arabic_moyassar", 1, null, later) { error("offline") }.getValue(1).text)
    }

    @Test
    fun aDownloadIsPreferredToTheCache() {
        store.readNotes("arabic_moyassar", 1) { mapOf(1 to StudyNote("cached", "")) }
        store.saveDownloadedNotes("arabic_moyassar", 1, mapOf(1 to StudyNote("downloaded", "")))
        assertEquals("downloaded", store.readNotes("arabic_moyassar", 1) { error("offline") }.getValue(1).text)
    }

    @Test
    fun clearingTheCacheNeverRemovesDownloads() {
        store.saveDownloadedNotes("arabic_moyassar", 1, mapOf(1 to StudyNote("downloaded", "")))
        store.readNotes("arabic_moyassar", 2) { mapOf(1 to StudyNote("cached", "")) }
        audioFile("Alafasy_128kbps", 1, 1, 10)
        store.clearTextCache()
        assertEquals(0L, store.textCacheBytes())
        assertEquals("downloaded", store.readNotes("arabic_moyassar", 1) { error("offline") }.getValue(1).text)
        assertEquals(1, store.audioUsage("Alafasy_128kbps", 7).files)
        assertFalse(store.audioCacheDirectory.startsWith(File(root, "downloads")))
    }

    @Test
    fun deletingADownloadLeavesTheCacheAndOtherItems() {
        store.saveDownloadedNotes("english_rwwad", 1, mapOf(1 to StudyNote("downloaded", "")))
        store.saveDownloadedNotes("english_saheeh", 1, mapOf(1 to StudyNote("other", "")))
        store.readNotes("english_rwwad", 2) { mapOf(1 to StudyNote("cached", "")) }
        store.deleteText("english_rwwad")
        assertEquals(OfflineUsage(0, 114, 0), store.textUsage("english_rwwad", 114))
        assertEquals(1, store.textUsage("english_saheeh", 114).files)
        assertEquals("cached", store.readNotes("english_rwwad", 2) { error("offline") }.getValue(1).text)
    }

    @Test
    fun anUnreadableSavedFileIsFetchedAgain() {
        store.saveDownloadedNotes("arabic_yaseer", 3, mapOf(1 to StudyNote("old", "")))
        store.downloadedNotes("arabic_yaseer", 3).writeText("not notes")
        assertEquals("fresh", store.readNotes("arabic_yaseer", 3) { mapOf(1 to StudyNote("fresh", "")) }.getValue(1).text)
    }

    @Test
    fun textUsageCountsSurahsAndTheEditionRecord() {
        (1..3).forEach { store.saveDownloadedNotes("arabic_nafahat", it, mapOf(1 to StudyNote("n", ""))) }
        val record = EditionRecord("QuranEnc", "1.0.21", 1_794_213_356L, 1_700_000_000_000L)
        store.writeEditionRecord("arabic_nafahat", record)
        val usage = store.textUsage("arabic_nafahat", 3)
        assertEquals(3, usage.files)
        assertEquals(OfflineState.Complete, usage.state)
        assertEquals(record, store.editionRecord("arabic_nafahat"))
        assertEquals(OfflineState.Partial, store.textUsage("arabic_nafahat", 114).state)
    }

    @Test
    fun anEditionRecordWithoutAProviderVersionReadsBack() {
        val record = EditionRecord("QuranCom", "", null, 5L)
        store.writeEditionRecord("ar-tafsir-ibn-kathir", record)
        assertEquals(record, store.editionRecord("ar-tafsir-ibn-kathir"))
        assertNull(store.editionRecord("english_rwwad"))
    }

    @Test
    fun audioIsFoundByItsAddressOnEitherHostOnlyOnceComplete() {
        val url = Reciter.ALAFASY.url(VerseKey(114, 6))
        assertEquals("https://mirrors.quranicaudio.com/everyayah/Alafasy_128kbps/114006.mp3", url)
        assertEquals("https://everyayah.com/data/Nasser_Alqatami_128kbps/001001.mp3", Reciter.QATAMI.url(VerseKey(1, 1)))
        assertNull(store.downloadedAudio(url))
        val file = store.audioFile(Reciter.ALAFASY.directory, 114, 6)
        file.parentFile!!.mkdirs()
        store.partialFile(file).writeBytes(ByteArray(5))
        assertNull(store.downloadedAudio(url))
        store.partialFile(file).renameTo(file)
        assertEquals(file, store.downloadedAudio(url))
        // A file downloaded from EveryAyah before the reciter moved hosts is the same file.
        assertEquals(file, store.downloadedAudio("https://everyayah.com/data/Alafasy_128kbps/114006.mp3"))
        assertNull(store.downloadedAudio("https://everyayah.com/data/../114006.mp3"))
        assertNull(store.downloadedAudio("https://mirrors.quranicaudio.com/everyayah/../114006.mp3"))
        assertNull(store.downloadedAudio("https://example.com/data/Alafasy_128kbps/114006.mp3"))
    }

    @Test
    fun audioUsageCountsCompleteAyatAndEveryByteOnDisk() {
        audioFile("Husary_128kbps", 1, 1, 100)
        audioFile("Husary_128kbps", 1, 2, 50)
        val partial = store.partialFile(store.audioFile("Husary_128kbps", 1, 3))
        partial.writeBytes(ByteArray(25))
        val usage = store.audioUsage("Husary_128kbps", 7)
        assertEquals(OfflineUsage(2, 7, 175), usage)
        assertEquals(OfflineState.Partial, usage.state)
        // A partial file alone still takes space, so it shows as partly downloaded and can be deleted.
        assertTrue(store.deleteAudio("Husary_128kbps"))
        partial.parentFile!!.mkdirs()
        partial.writeBytes(ByteArray(3))
        assertEquals(OfflineState.Partial, store.audioUsage("Husary_128kbps", 7).state)
        assertTrue(store.deleteAudio("Husary_128kbps"))
        assertEquals(OfflineState.None, store.audioUsage("Husary_128kbps", 7).state)
    }

    private fun audioFile(directory: String, surah: Int, ayah: Int, size: Int) {
        val file = store.audioFile(directory, surah, ayah)
        file.parentFile!!.mkdirs()
        file.writeBytes(ByteArray(size))
    }
}
