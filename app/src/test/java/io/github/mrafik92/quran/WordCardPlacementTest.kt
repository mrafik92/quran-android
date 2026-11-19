package io.github.mrafik92.quran

import androidx.compose.ui.geometry.Rect
import org.junit.Assert.assertEquals
import org.junit.Test

class WordCardPlacementTest {
    @Test
    fun portraitCardGoesToTheOtherHalf() {
        assertEquals(CardSide.Bottom, cardSide(Rect(680f, 750f, 830f, 840f), 1080f, 1920f))
        assertEquals(CardSide.Top, cardSide(Rect(100f, 1500f, 300f, 1590f), 1080f, 1920f))
    }

    @Test
    fun landscapeCardGoesBesideTheWord() {
        assertEquals(CardSide.Left, cardSide(Rect(1440f, 700f, 1760f, 920f), 1920f, 1080f))
        assertEquals(CardSide.Right, cardSide(Rect(200f, 100f, 500f, 300f), 1920f, 1080f))
    }
}
