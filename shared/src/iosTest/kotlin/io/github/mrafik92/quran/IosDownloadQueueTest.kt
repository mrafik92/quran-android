package io.github.mrafik92.quran

import platform.Foundation.NSUserDefaults
import kotlin.random.Random
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class IosDownloadQueueTest {
    private val suite = "io.github.mrafik92.quran.test-${Random.nextLong().toULong()}"
    private val preferences = UserDefaultsPreferences(suite)
    private val alafasy = DownloadItem.Recitation(Reciter.ALAFASY)
    private val ibnKathir = DownloadItem.Text(Edition.IBN_KATHIR)

    @AfterTest
    fun cleanUp() {
        NSUserDefaults.standardUserDefaults.removePersistentDomainForName(suite)
    }

    @Test
    fun queueIsSavedUnderAndroidsKeysAndIds() {
        val queue = IosDownloadQueue(preferences)
        queue.download(listOf(alafasy, ibnKathir, alafasy))
        assertEquals("reciter:ALAFASY,edition:IBN_KATHIR", preferences.string("queue"))
        assertFalse(preferences.boolean("paused", true))
        queue.pause()
        assertTrue(preferences.boolean("paused", false))

        val reopened = IosDownloadQueue(preferences)
        assertEquals(listOf(alafasy, ibnKathir), reopened.state.value.queue)
        assertTrue(reopened.state.value.paused)
    }

    @Test
    fun cancellingTheLastItemClearsPauseAndFailuresDropOutOfTheQueue() {
        val queue = IosDownloadQueue(preferences)
        queue.download(listOf(alafasy, ibnKathir))
        queue.pause()
        queue.cancel(alafasy)
        assertTrue(queue.state.value.paused)
        queue.cancel(ibnKathir)
        assertFalse(queue.state.value.paused)

        queue.download(listOf(ibnKathir))
        queue.started(ibnKathir)
        queue.progressed(ibnKathir, DownloadProgress(3, 114, 1000))
        assertEquals(3, queue.state.value.progress?.done)
        queue.failed(ibnKathir, noSpace = true)
        queue.stopped(ibnKathir)
        assertEquals(emptyList(), queue.state.value.queue)
        assertEquals(true, queue.state.value.failures[ibnKathir])
        assertNull(queue.state.value.active)
        assertFalse(queue.wants(ibnKathir))

        // Downloading it again clears the failure.
        queue.download(listOf(ibnKathir))
        assertTrue(queue.wants(ibnKathir))
        assertNull(queue.state.value.failures[ibnKathir])
    }

    @Test
    fun itemsThisBuildNoLongerOffersAreDropped() {
        preferences.edit {
            putString("queue", "reciter:GONE,edition:IBN_KATHIR,,reciter:ALAFASY")
            putBoolean("paused", false)
        }
        assertEquals(listOf(ibnKathir, alafasy), IosDownloadQueue(preferences).state.value.queue)
    }

    @Test
    fun ayahFilesRoundTripThroughTaskDescriptions() {
        val file = AyahFile("Alafasy_128kbps", 2, 255)
        assertEquals(file, AyahFile.parse(file.description))
        assertNull(AyahFile.parse("Alafasy_128kbps/2"))
        assertNull(AyahFile.parse(null))
    }
}
