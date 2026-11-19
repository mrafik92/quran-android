package io.github.mrafik92.quran

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class ArabicTextTest {
    @Test
    fun detailLinesUseTheArabicCommaAndSkipMissingParts() {
        assertEquals(
            "الصفحة ٥٠، عدد الآيات: ٢٠٠، مدنية",
            arabicList("الصفحة ${arabicNumber(50)}", "عدد الآيات: ${arabicNumber(200)}", null, "مدنية")
        )
        assertEquals("الآية ٣", arabicList("الآية ٣", null))
    }

    @Test
    fun separatorCannotBeMistakenForArabicZero() {
        // U+00B7 (·) and U+06F0/U+0660 (۰/٠) look alike beside Arabic-Indic digits.
        listOf('·', '٠', '۰', '.', '•').forEach { assertFalse(it in ArabicSeparator) }
    }

    @Test
    fun numbersUseArabicIndicDigits() {
        assertEquals("٢٨٣", arabicNumber(283))
    }
}
