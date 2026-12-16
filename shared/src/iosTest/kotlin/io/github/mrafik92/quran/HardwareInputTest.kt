package io.github.mrafik92.quran

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.window.Dialog
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class HardwareInputTest {
    @Test
    fun arrowsAndPageKeysTurnPagesFromRightToLeft() = runComposeUiTest {
        var page = -1
        setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                val pager = rememberPagerState(initialPage = 5) { 10 }
                page = pager.currentPage
                HorizontalPager(pager, Modifier.fillMaxSize().testTag("pager").pagerKeys(pager) { UnavailablePlayer() }) {
                    Text("$it")
                }
            }
        }
        waitForIdle()
        onNodeWithTag("pager").performKeyInput { pressKey(Key.DirectionLeft) }
        waitForIdle()
        assertEquals(6, page)
        onNodeWithTag("pager").performKeyInput { pressKey(Key.DirectionRight) }
        onNodeWithTag("pager").performKeyInput { pressKey(Key.DirectionRight) }
        waitForIdle()
        assertEquals(4, page)
        assertTrue(HardwareKeys.pageDown())
        waitForIdle()
        assertEquals(5, page)
        assertTrue(HardwareKeys.pageUp())
        waitForIdle()
        assertEquals(4, page)
    }

    @Test
    fun keysLeaveThePageAloneUnderAPanelInTheSameLayer() = runComposeUiTest {
        var panelOpen by mutableStateOf(true)
        var page = -1
        setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                val pager = rememberPagerState(initialPage = 5) { 10 }
                page = pager.currentPage
                HorizontalPager(pager, Modifier.fillMaxSize().testTag("pager").pagerKeys(pager) { UnavailablePlayer() }) {
                    Text("$it")
                }
                // As the surah panel does: drawn over the reader in its own layer, so the pager keeps focus.
                DismissOnBack(panelOpen) { panelOpen = false }
            }
        }
        waitForIdle()
        onNodeWithTag("pager").performKeyInput { pressKey(Key.DirectionLeft) }
        assertFalse(HardwareKeys.pageDown())
        waitForIdle()
        assertEquals(5, page)
        assertTrue(HardwareKeys.escape())
        waitForIdle()
        assertFalse(panelOpen)
        onNodeWithTag("pager").performKeyInput { pressKey(Key.DirectionLeft) }
        waitForIdle()
        assertEquals(6, page)
    }

    @Test
    fun escapeClosesTheDialogOnTopBeforeTheScreenBeneath() = runComposeUiTest {
        var screenOpen by mutableStateOf(true)
        var dialogOpen by mutableStateOf(true)
        var page = -1
        setContent {
            BackHandler(screenOpen) { screenOpen = false }
            val pager = rememberPagerState { 10 }
            page = pager.currentPage
            HorizontalPager(pager, Modifier.fillMaxSize().pagerKeys(pager) { UnavailablePlayer() }) { Box(Modifier.fillMaxSize()) }
            if (dialogOpen) {
                DismissOnBack { dialogOpen = false }
                Dialog(onDismissRequest = { dialogOpen = false }) { Text("dialog") }
            }
        }
        waitForIdle()
        // A sheet or dialog over the reader keeps Page Down from turning the page beneath it.
        assertFalse(HardwareKeys.pageDown())
        assertTrue(HardwareKeys.escape())
        waitForIdle()
        assertFalse(dialogOpen)
        assertTrue(screenOpen)
        assertTrue(HardwareKeys.pageDown())
        waitForIdle()
        assertEquals(1, page)
        assertTrue(HardwareKeys.escape())
        waitForIdle()
        assertFalse(screenOpen)
        assertFalse(HardwareKeys.escape())
    }
}
