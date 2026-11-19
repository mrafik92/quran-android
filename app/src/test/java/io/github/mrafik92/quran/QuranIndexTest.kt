package io.github.mrafik92.quran

import org.junit.Assert.assertEquals
import org.junit.Test

class QuranIndexTest {
    // The first six juz starts of the Madani mushaf.
    private val juzStarts = listOf(
        VerseKey(1, 1), VerseKey(2, 142), VerseKey(2, 253), VerseKey(3, 93), VerseKey(4, 24), VerseKey(4, 148)
    )

    @Test
    fun juzThatStartTogetherShareOneHeading() {
        val entries = surahIndexEntries(5, juzStarts)
        assertEquals(
            listOf(
                IndexEntry(VerseKey(1, 1), 1..1),
                IndexEntry(VerseKey(1, 1)),
                IndexEntry(VerseKey(2, 1)),
                IndexEntry(VerseKey(2, 142), 2..3),
                IndexEntry(VerseKey(3, 1)),
                IndexEntry(VerseKey(3, 93), 4..4),
                IndexEntry(VerseKey(4, 1)),
                IndexEntry(VerseKey(4, 24), 5..6),
                IndexEntry(VerseKey(5, 1))
            ),
            entries
        )
    }

    @Test
    fun everySurahAndJuzIsListedOnce() {
        val entries = surahIndexEntries(5, juzStarts)
        assertEquals((1..5).toList(), entries.filter { it.juz == null }.map { it.key.surah })
        assertEquals((1..6).toList(), entries.mapNotNull { it.juz }.flatMap { it.toList() })
    }
}
