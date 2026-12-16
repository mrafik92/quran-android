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
 * Compose on iOS gives a dialog or sheet its own back gesture, and an edge swipe over one reaches the app beneath it
 * too, so Back over the Downloads screen or the ayah sheet would also close the reader. Every handler is listed here
 * in the order it was first composed, and only the last enabled one takes Back, as Android's single dispatcher
 * does. Sheets, dialogs and menus add theirs through [DismissOnBack], so the one on top closes first.
 */
internal object BackHandlers {
    class Entry(val overlay: Boolean) {
        var enabled by mutableStateOf(false)
        var onBack: () -> Unit = {}
    }

    val entries = mutableStateListOf<Entry>()

    fun active(): Entry? = entries.lastOrNull { it.enabled }

    /** Whether a sheet, dialog or menu is open over the screen. */
    fun overlayOpen() = active()?.overlay == true

    /** Goes back as the back swipe would, for the Escape key. False when nothing takes Back. */
    fun back(): Boolean {
        val entry = active() ?: return false
        entry.onBack()
        return true
    }
}

@Composable
actual fun BackHandler(enabled: Boolean, onBack: () -> Unit) = ListedBackHandler(overlay = false, enabled, onBack)

@Composable
actual fun DismissOnBack(enabled: Boolean, onDismiss: () -> Unit) = ListedBackHandler(overlay = true, enabled, onDismiss)

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun ListedBackHandler(overlay: Boolean, enabled: Boolean, onBack: () -> Unit) {
    val entry = remember { BackHandlers.Entry(overlay) }
    DisposableEffect(entry) {
        BackHandlers.entries += entry
        onDispose { BackHandlers.entries -= entry }
    }
    SideEffect {
        entry.enabled = enabled
        entry.onBack = onBack
    }
    ComposeBackHandler(enabled && BackHandlers.active() === entry, onBack)
}

actual fun Modifier.excludeSystemGestures(): Modifier = this

@Composable
actual fun isLandscape(): Boolean = LocalWindowInfo.current.containerSize.let { it.width > it.height }

actual val NoFontPadding: PlatformTextStyle? = null
