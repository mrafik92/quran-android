package io.github.mrafik92.quran

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.PlatformTextStyle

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
