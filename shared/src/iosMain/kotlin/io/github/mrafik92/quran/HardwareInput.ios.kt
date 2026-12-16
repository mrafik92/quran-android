package io.github.mrafik92.quran

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusTarget
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import kotlinx.coroutines.launch

/**
 * A keyboard on an iPad or a Mac turns the reader's pages. The mushaf reads right to left, so Left goes forward as a
 * swipe to the right does, and Right goes back. The pager takes focus when it appears, so the arrows reach it at
 * once. Page Up and Page Down come through [HardwareKeys] instead.
 */
@Composable
actual fun Modifier.pagerKeys(pager: PagerState): Modifier {
    val platform = LocalQuranPlatform.current
    // The player is asked for only when Space is pressed.
    return pagerKeys(pager) { platform.player }
}

@Composable
internal fun Modifier.pagerKeys(pager: PagerState, player: () -> RecitationPlayer): Modifier {
    val scope = rememberCoroutineScope()
    val focus = remember { FocusRequester() }
    val turn: (Int) -> Unit = remember(pager, scope) {
        { by: Int ->
            val target = (pager.currentPage + by).coerceIn(0, pager.pageCount - 1)
            if (target != pager.currentPage) scope.launch { pager.animateScrollToPage(target) }
        }
    }
    LaunchedEffect(focus) { focus.requestFocus() }
    DisposableEffect(turn) {
        HardwareKeys.pagers += turn
        onDispose { HardwareKeys.pagers -= turn }
    }
    return onKeyEvent { event ->
        if (event.type != KeyEventType.KeyDown || event.hasModifier()) return@onKeyEvent false
        when (event.key) {
            // A menu or the surah panel can cover the pager without taking focus from it. The page beneath stays
            // put, as it does for Page Up and Page Down.
            Key.DirectionLeft, Key.DirectionRight -> {
                if (BackHandlers.overlayOpen()) return@onKeyEvent false
                turn(if (event.key == Key.DirectionLeft) 1 else -1)
            }
            Key.Spacebar -> {
                // Space pauses and resumes what the player holds; it starts nothing new.
                val recitation = player()
                val state = recitation.state.value
                if (state.title == null || state.error != null) return@onKeyEvent false
                if (state.playing) recitation.pause() else recitation.resume()
            }
            else -> return@onKeyEvent false
        }
        true
    }.focusRequester(focus).focusTarget()
}

/** Command, Control, Option and Shift combinations belong to the system and to text fields. */
private fun KeyEvent.hasModifier() = isMetaPressed || isCtrlPressed || isAltPressed || isShiftPressed

/**
 * The keys the Swift app takes as UIKit key commands, which arrive whichever of Compose's layers has focus:
 * Escape goes back as the edge swipe does, closing the sheet, dialog or menu on top, then practice, the study view
 * and the reader in turn, and Page Up and Page Down turn the reader's pages while nothing covers them.
 */
object HardwareKeys {
    internal val pagers = mutableListOf<(Int) -> Unit>()

    fun escape(): Boolean = BackHandlers.back()

    fun pageDown(): Boolean = turn(1)

    fun pageUp(): Boolean = turn(-1)

    private fun turn(by: Int): Boolean {
        if (BackHandlers.overlayOpen()) return false
        val pager = pagers.lastOrNull() ?: return false
        pager(by)
        return true
    }
}

actual fun Modifier.onSecondaryClick(key: Any?, onPress: (Offset) -> Unit): Modifier = pointerInput(key) {
    awaitEachGesture {
        val event = awaitPointerEvent(PointerEventPass.Initial)
        if (event.type != PointerEventType.Press || !event.buttons.isSecondaryPressed) return@awaitEachGesture
        val change = event.changes.first()
        change.consume()
        onPress(change.position)
        // Keep the rest of the click from the tap detector beneath, which would select the ayah.
        do {
            val next = awaitPointerEvent(PointerEventPass.Initial)
            next.changes.forEach { it.consume() }
        } while (next.changes.any { it.pressed })
    }
}
