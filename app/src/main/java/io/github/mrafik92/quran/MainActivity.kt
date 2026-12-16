package io.github.mrafik92.quran

import android.animation.ValueAnimator
import android.content.Context
import android.content.res.Configuration
import android.graphics.Color as AndroidColor
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.toArgb
import java.util.Locale

/**
 * Hosts the shared [QuranApp]: it forces Arabic, draws edge to edge in the theme's colors, connects the
 * platform's media controller, and reports whether the app is visible and in front.
 */
class MainActivity : ComponentActivity() {
    private val quranLoader: QuranLoader by viewModels()
    private val settings by lazy { readerSettings() }
    private lateinit var platform: AndroidQuranPlatform
    private var darkTheme by mutableStateOf(false)
    private var readerForeground by mutableStateOf(false)
    // Recitation stops once the app is no longer visible, such as when the screen locks.
    private var appVisible by mutableStateOf(false)

    private companion object {
        var openedInProcess = false
    }

    override fun attachBaseContext(newBase: Context) {
        // Select Arabic for both app resources and the Material controls supplied by libraries.
        val arabic = Configuration().apply { setLocale(Locale.forLanguageTag("ar")) }
        super.attachBaseContext(newBase.createConfigurationContext(arabic))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        darkTheme = settings.darkTheme
        applyWindowTheme()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) setTranslucent(false)
        val animateOpening = !openedInProcess && savedInstanceState == null && launchAnimationsEnabled()
        // Downloads stopped by the app being closed continue from where they were.
        DownloadQueue.restore(this)
        openedInProcess = true
        platform = AndroidQuranPlatform(this, surahs = { quranLoader.quran?.surahs }, settings.playbackSpeed)
        setContent {
            QuranApp(
                platform, settings, quranLoader.quran, quranLoader.loadError, animateOpening,
                darkTheme = darkTheme,
                onDarkTheme = { dark ->
                    darkTheme = dark
                    applyWindowTheme()
                },
                visible = appVisible,
                foreground = readerForeground
            )
        }
    }

    private fun applyWindowTheme() {
        val palette = if (darkTheme) DarkMushaf else LightMushaf
        val transparent = AndroidColor.TRANSPARENT
        val bars = if (darkTheme) SystemBarStyle.dark(transparent) else SystemBarStyle.light(transparent, transparent)
        enableEdgeToEdge(statusBarStyle = bars, navigationBarStyle = bars)
        window.setBackgroundDrawable(ColorDrawable(palette.paper.toArgb()))
    }

    private fun launchAnimationsEnabled(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) ValueAnimator.areAnimatorsEnabled()
        else Settings.Global.getFloat(contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) != 0f

    override fun onStart() {
        super.onStart()
        appVisible = true
    }

    override fun onStop() {
        appVisible = false
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        readerForeground = true
    }

    override fun onPause() {
        readerForeground = false
        super.onPause()
    }

    override fun onDestroy() {
        if (::platform.isInitialized) platform.player.release(isFinishing)
        super.onDestroy()
    }
}
