package io.github.mrafik92.quran

import org.junit.Assert.assertEquals
import org.junit.Test

class QuranIndexTest {
    // The first six juz starts of the Madani mushaf.
    private val juzStarts = listOf(
        VerseKey(1, 1), VerseKey(2, 142), VerseKey(2, 253), VerseKey(3, 93), VerseKey(4, 24), VerseKey(4, 148)
    )

    @Test
    fun eachSurahIsInTheJuzWhereItsFirstAyahIs() {
        // Al-Baqara starts in juz 1, Al Imran inside juz 3, An-Nisa in juz 4 and Al-Ma'ida in juz 6.
        assertEquals(listOf(1, 1, 3, 4, 6), surahStartJuz(5, juzStarts))
    }

    @Test
    fun aSurahThatOpensAJuzIsInThatJuz() {
        assertEquals(listOf(1, 2), surahStartJuz(2, listOf(VerseKey(1, 1), VerseKey(2, 1))))
    }
}
