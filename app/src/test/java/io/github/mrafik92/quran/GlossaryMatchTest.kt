package io.github.mrafik92.quran

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GlossaryMatchTest {
    @Test
    fun matchesAStandaloneWordAcrossUthmaniReadingMarks() {
        assertEquals(1, glossaryMatchLength(listOf("فَلَمَّا", "وَأَجْمَعُوٓا۟"), 1, "وَأَجْمَعُوا"))
    }

    @Test
    fun acceptsOnlyAContiguousPhraseThatIncludesTheSelection() {
        val words = listOf("بِسْمِ", "ٱللَّهِ", "ٱلرَّحْمَٰنِ", "ٱلرَّحِيمِ")
        assertEquals(2, glossaryMatchLength(words, 0, "بِسْمِ اللهِ"))
        assertNull(glossaryMatchLength(words, 3, "بِسْمِ اللهِ"))
        assertNull(glossaryMatchLength(words, 0, "بِسْمِ الرَّحِيمِ"))
    }

    @Test
    fun repeatedWordNeedsAUniquePhrase() {
        val words = listOf("ٱللَّهُ", "أَحَدٌ", "ٱللَّهُ", "ٱلصَّمَدُ")
        assertNull(glossaryMatchLength(words, 2, "الله"))
        assertEquals(2, glossaryMatchLength(words, 2, "الله الصمد"))
    }
}
