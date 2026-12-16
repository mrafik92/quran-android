package io.github.mrafik92.quran

import android.content.res.Configuration
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.PlatformTextStyle
import androidx.activity.compose.BackHandler as ActivityBackHandler

@Composable
actual fun BackHandler(enabled: Boolean, onBack: () -> Unit) = ActivityBackHandler(enabled, onBack)

actual fun Modifier.excludeSystemGestures(): Modifier = systemGestureExclusion()

@Composable
actual fun isLandscape(): Boolean = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE

actual val NoFontPadding: PlatformTextStyle? = PlatformTextStyle(includeFontPadding = false)
