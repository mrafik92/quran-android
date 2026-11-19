package io.github.mrafik92.quran

import android.app.Application
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException

private const val LogoMotionMillis = 700

@Composable
internal fun QuranOpening(animate: Boolean, onFinished: () -> Unit) {
    val progress = remember { Animatable(if (animate) 0f else 1f) }
    LaunchedEffect(animate) {
        if (animate) {
            progress.animateTo(1f, tween(LogoMotionMillis, easing = FastOutSlowInEasing))
            onFinished()
        } else {
            progress.snapTo(1f)
        }
    }
    val backdrop = if (LocalMushafPalette.current.dark) Color(0x6B4B3D24) else Color(0x6BE4D0A9)
    val logoBackground = colorResource(R.color.ic_launcher_background)
    val skip = if (animate) Modifier.clickable(
        interactionSource = null,
        indication = null,
        onClickLabel = stringResource(R.string.skip_opening_animation),
        onClick = onFinished
    ) else Modifier

    Box(Modifier.fillMaxSize().background(MushafPaper).then(skip), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.size(144.dp), contentAlignment = Alignment.Center) {
                Box(
                    Modifier.size(126.dp)
                        .graphicsLayer {
                            scaleX = 1f + 0.42f * (1f - progress.value)
                            scaleY = scaleX
                        }
                        .background(backdrop, CircleShape)
                )
                Image(
                    painter = painterResource(R.drawable.ic_launcher_foreground),
                    contentDescription = stringResource(R.string.app_name),
                    modifier = Modifier.size(112.dp)
                        .graphicsLayer {
                            val remaining = 1f - progress.value
                            scaleX = 1f + 0.20f * remaining
                            scaleY = scaleX
                            rotationZ = -55f * remaining
                        }
                        .background(logoBackground, CircleShape)
                )
            }
            Text(
                stringResource(R.string.opening_title),
                color = MushafInk,
                fontFamily = FontFamily.Serif,
                fontSize = 27.sp,
                textAlign = TextAlign.Center
            )
        }
    }
}

internal class QuranLoader(application: Application) : AndroidViewModel(application) {
    var quran by mutableStateOf<Quran?>(null)
        private set
    var loadError by mutableStateOf(false)
        private set

    init {
        viewModelScope.launch {
            try {
                quran = withContext(Dispatchers.IO) { Quran.load(application.assets) }
            } catch (_: IOException) {
                loadError = true
            } catch (_: IllegalStateException) {
                loadError = true
            }
        }
    }
}
