package io.github.mrafik92.quran

import kotlinx.coroutines.runBlocking
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/**
 * The study view offline on iOS, through the app's own NSURLSession client rather than a mock: a request to a host
 * that can't be reached fails as an ordinary exception, which the study view shows as its load error, and a saved
 * surah still shows when the week-old refresh of Ibn Kathir fails.
 */
class OfflineStudyTest {
    private val root = temporaryDirectory("offline-study")
    private val store = OfflineStore(root)

    // Port 9 on the loopback address refuses at once, as a device with no connection does.
    private val unreachable = "http://127.0.0.1:9/api/v4/tafsirs/14/by_chapter/86"

    @AfterTest
    fun cleanUp() {
        store.files.deleteRecursively(root)
    }

    @Test
    fun anUnreachableHostFailsWithAnExceptionTheStudyViewCatches() = runBlocking {
        // notesFor turns any Exception other than cancellation into Notes.Unavailable, the visible load error.
        assertFailsWith<Exception> { fetchText(unreachable, timeoutMillis = 5_000) }
        Unit
    }

    @Test
    fun aSavedSurahStillShowsWhenItsRefreshFailsOffline() = runBlocking {
        val saved = mapOf(15 to StudyNote("أي يمكرون بالناس في دعوتهم إلى خلاف القرآن.", ""))
        val week = 7 * 24 * 60 * 60 * 1000L
        store.readNotes("ar-tafsir-ibn-kathir", 86, week) { saved }
        val later = currentTimeMillis() + 2 * week
        val shown = store.readNotes("ar-tafsir-ibn-kathir", 86, week, now = later) {
            mapOf(1 to StudyNote(fetchText(unreachable, timeoutMillis = 5_000), ""))
        }
        assertEquals(saved, shown)
    }

    @Test
    fun withNothingSavedTheFailureReachesTheStudyView() = runBlocking {
        assertFailsWith<Exception> {
            store.readNotes("arabic_mokhtasar", 2) { mapOf(1 to StudyNote(fetchText(unreachable, timeoutMillis = 5_000), "")) }
        }
        Unit
    }
}
