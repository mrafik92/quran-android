package io.github.mrafik92.quran

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PageNumberInputTest {
    @Test
    fun keepsDigitsFromEachScriptAsWestern() {
        assertEquals("604", westernDigits("604"))
        assertEquals("604", westernDigits("٦٠٤"))
        assertEquals("604", westernDigits("۶۰۴"))
        assertEquals("0123456789", westernDigits("٠١٢٣٤٥٦٧٨٩"))
        assertEquals("0123456789", westernDigits("۰۱۲۳۴۵۶۷۸۹"))
        assertEquals("49", westernDigits("٤9"))
    }

    @Test
    fun dropsEverythingElse() {
        assertEquals("12", westernDigits(" 1-2."))
        assertEquals("", westernDigits("صفحة"))
    }

    @Test
    fun readsPagesInRange() {
        assertEquals(1, pageNumberOrNull("1", 604))
        assertEquals(49, pageNumberOrNull("٤٩", 604))
        assertEquals(604, pageNumberOrNull("۶۰۴", 604))
        assertEquals(49, pageNumberOrNull(" 49 ", 604))
    }

    @Test
    fun rejectsPagesOutOfRangeOrMalformed() {
        assertNull(pageNumberOrNull("", 604))
        assertNull(pageNumberOrNull("0", 604))
        assertNull(pageNumberOrNull("٠", 604))
        assertNull(pageNumberOrNull("605", 604))
        assertNull(pageNumberOrNull("999", 604))
        assertNull(pageNumberOrNull("4a9", 604))
    }
}
