package io.github.mrafik92.quran

import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Dp

/**
 * Compose draws dialogs in the app's window, centring each in the safe area it is measured in. The card is moved
 * from there to [side], ending [margin] from the edge as a dialog window placed by gravity does on Android.
 */
actual fun Modifier.dialogAt(side: CardSide, margin: Dp): Modifier = layout { measurable, constraints ->
    val card = measurable.measure(constraints)
    val gap = margin.roundToPx()
    // How far the centred card sits from each edge, along each axis.
    val aside = if (constraints.hasBoundedWidth) (constraints.maxWidth - card.width) / 2 else gap
    val above = if (constraints.hasBoundedHeight) (constraints.maxHeight - card.height) / 2 else gap
    val x = when (side) {
        CardSide.Left -> gap - aside
        CardSide.Right -> aside - gap
        CardSide.Top, CardSide.Bottom -> 0
    }
    val y = when (side) {
        CardSide.Top -> gap - above
        CardSide.Bottom -> above - gap
        CardSide.Left, CardSide.Right -> 0
    }
    layout(card.width, card.height) { card.place(x, y) }
}
