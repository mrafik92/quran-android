package io.github.mrafik92.quran

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class WordRefTest {
    private val ayah5 = VerseKey(2, 5)
    private val ayah6 = VerseKey(2, 6)
    private val order = listOf(
        WordRef(ayah5, 1), WordRef(ayah5, 2), WordRef(ayah5, 3),
        WordRef(ayah6, 1), WordRef(ayah6, 2)
    )

    @Test
    fun restOfAyahFollowsTheNextHiddenWordIntoTheNextAyah() {
        assertEquals(listOf(WordRef(ayah6, 1), WordRef(ayah6, 2)), restOfAyah(order, order.take(3).toSet()))
    }

    @Test
    fun wordReferencesRoundTripThroughTheirSavedForm() {
        val word = WordRef(VerseKey(114, 6), 4)
        assertEquals(word, WordRef.parse(word.toString()))
        assertNull(WordRef.parse("114:6"))
        assertNull(WordRef.parse("114:6:x"))
    }
}
