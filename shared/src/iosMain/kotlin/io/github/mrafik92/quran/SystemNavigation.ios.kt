package io.github.mrafik92.quran

import androidx.compose.runtime.Composable
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.backhandler.BackHandler as ComposeBackHandler

@OptIn(ExperimentalComposeUiApi::class)
@Composable
actual fun BackHandler(enabled: Boolean, onBack: () -> Unit) = ComposeBackHandler(enabled, onBack)

actual fun Modifier.excludeSystemGestures(): Modifier = this

@Composable
actual fun isLandscape(): Boolean = LocalWindowInfo.current.containerSize.let { it.width > it.height }

actual val NoFontPadding: PlatformTextStyle? = null
