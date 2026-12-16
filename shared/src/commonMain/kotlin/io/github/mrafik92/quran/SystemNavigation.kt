package io.github.mrafik92.quran

import androidx.compose.foundation.pager.PagerState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.text.PlatformTextStyle
import kotlinx.coroutines.launch

/**
 * Calls [onBack] for the system's back action while [enabled]: the back gesture or button on Android, and the
 * edge swipe that Compose offers on iOS. The most recently composed enabled handler wins.
 */
@Composable
expect fun BackHandler(enabled: Boolean = true, onBack: () -> Unit)

/**
 * Keeps the system's own edge gestures, such as Android's back swipe, out of this element, so a drag that starts
 * there reaches the app. Nothing on platforms whose gestures don't compete with the app's.
 */
expect fun Modifier.excludeSystemGestures(): Modifier

/**
 * Whether the window is wider than it is tall, which shows the reader one ayah at a time. Android reads the
 * configuration's orientation, which is right from the first frame.
 */
@Composable
expect fun isLandscape(): Boolean

/** Text without the extra room Android can add above and below a line for tall glyphs. Null where there is none. */
expect val NoFontPadding: PlatformTextStyle?

/**
 * Hardware keys for a [pager] of pages or ayat that reads right to left: Left and Page Down go forward, Right and
 * Page Up go back, and Space pauses or resumes the reciter. Nothing on Android, whose reader has never taken keys.
 */
@Composable
expect fun Modifier.pagerKeys(pager: PagerState): Modifier

/**
 * Calls [onPress] at a secondary click's position, from a mouse's right button or a two-finger trackpad click, as a
 * long press there would. [key] restarts it as `pointerInput`'s does. Nothing on Android, where a word's meaning
 * opens with a long press only.
 */
expect fun Modifier.onSecondaryClick(key: Any?, onPress: (Offset) -> Unit): Modifier

/**
 * Lets Back, and Escape on a keyboard, close the sheet, dialog or menu this is composed with, while [enabled].
 * Nothing on Android, where each takes Back itself. On iOS it takes the back swipe, which would otherwise reach
 * the screen beneath and close it instead.
 */
@Composable
expect fun DismissOnBack(enabled: Boolean = true, onDismiss: () -> Unit)

/** [DismissOnBack] for a bottom sheet, which first slides away as it does when swiped down. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DismissSheetOnBack(state: SheetState, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    DismissOnBack { scope.launch { state.hide() }.invokeOnCompletion { onDismiss() } }
}
