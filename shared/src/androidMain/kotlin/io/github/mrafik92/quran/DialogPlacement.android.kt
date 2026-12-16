package io.github.mrafik92.quran

import android.annotation.SuppressLint
import android.view.Gravity
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.window.DialogWindowProvider

/** Android gives each dialog its own window, so the window is moved, from inside the dialog's content. */
actual fun Modifier.dialogAt(side: CardSide, margin: Dp): Modifier = composed {
    val window = (LocalView.current.parent as? DialogWindowProvider)?.window
    val offset = with(LocalDensity.current) { margin.roundToPx() }
    if (window != null) {
        SideEffect {
            window.attributes = window.attributes.apply {
                gravity = side.gravity
                x = if (side == CardSide.Left || side == CardSide.Right) offset else 0
                y = if (side == CardSide.Top || side == CardSide.Bottom) offset else 0
            }
        }
    }
    Modifier
}

/** Sides follow the screen, not the reading direction. */
private val CardSide.gravity: Int
    @SuppressLint("RtlHardcoded")
    get() = when (this) {
        CardSide.Top -> Gravity.TOP or Gravity.CENTER_HORIZONTAL
        CardSide.Bottom -> Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
        CardSide.Left -> Gravity.LEFT or Gravity.CENTER_VERTICAL
        CardSide.Right -> Gravity.RIGHT or Gravity.CENTER_VERTICAL
    }
