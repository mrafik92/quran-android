package io.github.mrafik92.quran

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalTestApi::class)
class DialogPlacementTest {
    @Test
    fun cardMovesToEachSideOfTheScreen() = runComposeUiTest {
        var side by mutableStateOf(CardSide.Top)
        setContent {
            Box(Modifier.fillMaxSize().testTag("screen"))
            Dialog(onDismissRequest = {}, properties = DialogProperties(usePlatformDefaultWidth = false)) {
                Box(Modifier.dialogAt(side, 16.dp).size(100.dp, 50.dp).testTag("card"))
            }
        }
        val screen = onNodeWithTag("screen").getBoundsInRoot()
        fun card(at: CardSide): DpRect {
            side = at
            waitForIdle()
            return onNodeWithTag("card").getBoundsInRoot()
        }
        val middle = (screen.right - 100.dp) / 2
        val centre = (screen.bottom - 50.dp) / 2
        assertEquals(DpRect(middle, 16.dp, middle + 100.dp, 66.dp), card(CardSide.Top))
        assertEquals(DpRect(middle, screen.bottom - 66.dp, middle + 100.dp, screen.bottom - 16.dp), card(CardSide.Bottom))
        assertEquals(DpRect(16.dp, centre, 116.dp, centre + 50.dp), card(CardSide.Left))
        assertEquals(DpRect(screen.right - 116.dp, centre, screen.right - 16.dp, centre + 50.dp), card(CardSide.Right))
    }
}
