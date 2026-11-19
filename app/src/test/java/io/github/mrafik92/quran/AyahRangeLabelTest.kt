package io.github.mrafik92.quran

import org.junit.Assert.assertEquals
import org.junit.Test

class AyahRangeLabelTest {
    @Test
    fun rangeUsesArabicDigitsAndAnEnDash() {
        assertEquals("٢٨٤–٢٨٥", ayahRangeLabel(284, 285))
    }

    @Test
    fun singleAyahShowsOneNumber() {
        assertEquals("٧", ayahRangeLabel(7, 7))
    }
}
