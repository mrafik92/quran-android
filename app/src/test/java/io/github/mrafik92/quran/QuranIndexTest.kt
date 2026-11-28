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

    @Test
    fun surahsAreGroupedByTheJuzTheyStartIn() {
        // Juz 2 and 5 have no surah start, so they join the labels of juz 3 and juz 6.
        assertEquals(
            listOf(JuzGroup(1..1, listOf(1, 2)), JuzGroup(2..3, listOf(3)), JuzGroup(4..4, listOf(4)), JuzGroup(5..6, listOf(5))),
            surahJuzGroups(surahStartJuz(5, juzStarts), 6)
        )
    }

    @Test
    fun aLastJuzWithNoSurahStartJoinsTheLastGroup() {
        assertEquals(listOf(JuzGroup(1..3, listOf(1, 2))), surahJuzGroups(listOf(1, 1), 3))
    }
}
