package io.github.mrafik92.quran

import org.junit.Assert.assertEquals
import org.junit.Test

class RecentSearchTest {
    @Test
    fun theNewestSearchComesFirst() {
        assertEquals(listOf("الكهف", "البقرة"), addRecentSearch(listOf("البقرة"), "الكهف"))
    }

    @Test
    fun aRepeatedSearchMovesToTheTopInsteadOfRepeating() {
        assertEquals(listOf("البقرة", "الكهف"), addRecentSearch(listOf("الكهف", "البقرة"), "البقرة"))
    }

    @Test
    fun harakatSpacingAndCaseDoNotMakeANewEntry() {
        assertEquals(listOf("الرَّحْمَن"), addRecentSearch(listOf("الرحمن"), "  الرَّحْمَن "))
        assertEquals(listOf("baqara"), addRecentSearch(listOf("Baqara"), "baqara"))
        assertEquals(listOf("ال كهف"), addRecentSearch(emptyList(), "ال   كهف"))
    }

    @Test
    fun blankSearchesAreNotKept() {
        assertEquals(listOf("الكهف"), addRecentSearch(listOf("الكهف"), "   "))
    }

    @Test
    fun theOldestSearchesDropOffPastTheLimit() {
        val history = (1..RecentSearchLimit).map { "سورة $it" }
        val updated = addRecentSearch(history, "الكهف")
        assertEquals(RecentSearchLimit, updated.size)
        assertEquals("الكهف", updated.first())
        assertEquals("سورة ${RecentSearchLimit - 1}", updated.last())
    }
}
