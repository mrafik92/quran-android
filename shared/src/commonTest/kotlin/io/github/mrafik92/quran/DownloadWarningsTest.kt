package io.github.mrafik92.quran

import kotlin.test.Test
import kotlin.test.assertEquals

class DownloadWarningsTest {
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
}
