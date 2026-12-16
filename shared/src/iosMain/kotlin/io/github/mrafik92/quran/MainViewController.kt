package io.github.mrafik92.quran

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.ComposeUIViewController
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSOperationQueue
import platform.UIKit.UIAccessibilityIsReduceMotionEnabled
import platform.UIKit.UIColor
import platform.UIKit.UISceneDidActivateNotification
import platform.UIKit.UISceneDidEnterBackgroundNotification
import platform.UIKit.UISceneWillDeactivateNotification
import platform.UIKit.UISceneWillEnterForegroundNotification
import platform.UIKit.UIViewController

/**
 * What the app needs from the view controller that hosts it, which only that controller can change on iOS. The
 * Swift app implements it.
 */
interface IosWindow {
    /** Sets the status bar's style for [dark] and paints [paper] behind the app, as Android's window background. */
    fun themeChanged(dark: Boolean, paper: UIColor)

    /** Hides the status bar and the home indicator while [hidden], as the full-screen ayah reader does. */
    fun systemBarsHidden(hidden: Boolean)
}

/**
 * The shared [QuranApp] in a view controller for the Swift app: Arabic from right to left, the theme passed on to
 * [window], and the app's visibility followed through its scene, as Android's activity reports it.
 */
@Suppress("FunctionName", "unused")
fun MainViewController(window: IosWindow): UIViewController {
    val platform = IosQuranPlatform(window::systemBarsHidden)
    val settings = ReaderSettings(UserDefaultsPreferences("reader"))
    val scene = SceneState()
    val animateOpening = !UIAccessibilityIsReduceMotionEnabled()
    window.applyTheme(settings.darkTheme)
    return ComposeUIViewController {
        var darkTheme by remember { mutableStateOf(settings.darkTheme) }
        val loaded by produceState<Result<Quran>?>(null) {
            value = withContext(IoDispatcher) {
                runCatching { Quran.load(platform.assets, MadaniPage.hasTajweed(platform.assets)) }
            }
        }
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
            Box(Modifier.fillMaxSize()) {
                QuranApp(
                    platform, settings, loaded?.getOrNull(), loadError = loaded?.isFailure == true, animateOpening,
                    darkTheme = darkTheme,
                    onDarkTheme = { dark ->
                        darkTheme = dark
                        window.applyTheme(dark)
                    },
                    visible = scene.visible,
                    foreground = scene.foreground
                )
                Message(platform.message)
            }
        }
    }
}

private fun IosWindow.applyTheme(dark: Boolean) {
    val paper = (if (dark) DarkMushaf else LightMushaf).paper.toArgb()
    fun channel(shift: Int) = ((paper shr shift) and 0xFF) / 255.0
    themeChanged(dark, UIColor(red = channel(16), green = channel(8), blue = channel(0), alpha = 1.0))
}

/** Whether the app's scene is on screen and whether it is active, from UIKit's scene notifications. */
private class SceneState {
    var visible by mutableStateOf(true)
        private set
    var foreground by mutableStateOf(true)
        private set

    init {
        observe(UISceneWillEnterForegroundNotification) { visible = true }
        observe(UISceneDidActivateNotification) {
            visible = true
            foreground = true
        }
        observe(UISceneWillDeactivateNotification) { foreground = false }
        observe(UISceneDidEnterBackgroundNotification) {
            foreground = false
            visible = false
        }
    }

    private fun observe(name: String?, action: () -> Unit) {
        NSNotificationCenter.defaultCenter.addObserverForName(name, null, NSOperationQueue.mainQueue) { action() }
    }
}

/**
 * A message shown briefly near the bottom of the screen without taking focus, as an Android toast is, for
 * [IosQuranPlatform.showMessage].
 */
@Composable
private fun Message(messages: MutableStateFlow<String?>) {
    val message by messages.collectAsState()
    var shown by remember { mutableStateOf("") }
    LaunchedEffect(message) {
        val current = message ?: return@LaunchedEffect
        shown = current
        // Android's short toast duration.
        delay(2000)
        messages.compareAndSet(current, null)
    }
    Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing), contentAlignment = Alignment.BottomCenter) {
        AnimatedVisibility(message != null, enter = fadeIn(), exit = fadeOut()) {
            Text(
                shown,
                Modifier.padding(bottom = 64.dp, start = 24.dp, end = 24.dp).widthIn(max = 480.dp)
                    .background(Color(0xFF3C3C3C), RoundedCornerShape(24.dp))
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                style = TextStyle(color = Color.White, fontFamily = InterfaceFont, fontSize = 14.sp, textAlign = TextAlign.Center)
            )
        }
    }
}
