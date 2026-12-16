package io.github.mrafik92.quran

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.backhandler.BackHandler as ComposeBackHandler

/**
 * Compose on iOS gives a dialog its own back gesture, and an edge swipe over the dialog reaches the app beneath it
 * too, so Back in the Downloads screen would also close the reader. Every handler is listed here in the order it
 * was first composed, and only the last enabled one, the dialog's while one is open, takes Back, as Android's
 * single dispatcher does.
 */
private object BackHandlers {
    class Entry {
        var enabled by mutableStateOf(false)
    }

    val entries = mutableStateListOf<Entry>()

    fun active(): Entry? = entries.lastOrNull { it.enabled }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
actual fun BackHandler(enabled: Boolean, onBack: () -> Unit) {
    val entry = remember { BackHandlers.Entry() }
    DisposableEffect(entry) {
        BackHandlers.entries += entry
        onDispose { BackHandlers.entries -= entry }
    }
    SideEffect { entry.enabled = enabled }
    ComposeBackHandler(enabled && BackHandlers.active() === entry, onBack)
}

actual fun Modifier.excludeSystemGestures(): Modifier = this

@Composable
actual fun isLandscape(): Boolean = LocalWindowInfo.current.containerSize.let { it.width > it.height }

actual val NoFontPadding: PlatformTextStyle? = null
