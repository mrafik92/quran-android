package io.github.mrafik92.quran

import org.junit.Assert.assertEquals
import org.junit.Test

class SharedNoteRangesTest {
    private fun notes(vararg texts: String) =
        texts.withIndex().associate { (index, text) -> index + 1 to StudyNote(text, "") }

    @Test
    fun consecutiveAyatWithTheSameNoteShareOneRange() {
        val ranges = sharedNoteRanges(notes("a", "b", "c", "c", "c", "d"))
        assertEquals(mapOf(3 to 3..5, 4 to 3..5, 5 to 3..5), ranges)
    }

    @Test
    fun aRunAtTheStartOrEndOfTheSurahIsJoined() {
        assertEquals(mapOf(1 to 1..2, 2 to 1..2, 4 to 4..5, 5 to 4..5), sharedNoteRanges(notes("a", "a", "b", "c", "c")))
    }

    @Test
    fun repeatedAyatFurtherApartKeepTheirOwnNotes() {
        // Ar-Rahman's refrain has the same tafseer each time, but each one is explained where it appears.
        assertEquals(emptyMap<Int, IntRange>(), sharedNoteRanges(notes("a", "refrain", "b", "refrain")))
    }

    @Test
    fun differentFootnotesKeepNotesApart() {
        val notes = mapOf(1 to StudyNote("a", "[1]"), 2 to StudyNote("a", "[2]"))
        assertEquals(emptyMap<Int, IntRange>(), sharedNoteRanges(notes))
    }

    @Test
    fun blankNotesAreNotJoined() {
        assertEquals(emptyMap<Int, IntRange>(), sharedNoteRanges(notes("", "")))
    }
}
