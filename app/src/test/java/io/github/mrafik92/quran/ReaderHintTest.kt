package io.github.mrafik92.quran

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReaderHintTest {
    @Test
    fun hintsComeOneAtATimeInOrder() {
        val dismissed = mutableSetOf<ReaderHint>()
        val shown = generateSequence {
            nextReaderHint(dismissed, largeText = false, hasWords = true, hasTajweed = true, rested = true)
                ?.also { dismissed += it }
        }.toList()
        assertEquals(listOf(ReaderHint.WordMeaning, ReaderHint.SurahName, ReaderHint.TajweedKey), shown)
    }

    @Test
    fun nextHintWaitsForAnotherPage() {
        assertNull(nextReaderHint(setOf(ReaderHint.WordMeaning), false, true, true, rested = false))
    }

    @Test
    fun pinchHintShowsAsSoonAsLargeTextIsOn() {
        assertEquals(ReaderHint.Pinch, nextReaderHint(emptySet(), largeText = true, hasWords = true, hasTajweed = true, rested = false))
        assertNull(nextReaderHint(setOf(ReaderHint.Pinch), largeText = true, hasWords = true, hasTajweed = true, rested = false))
    }

    @Test
    fun hintsForMissingFeaturesAreSkipped() {
        assertEquals(ReaderHint.SurahName, nextReaderHint(emptySet(), false, hasWords = false, hasTajweed = false, rested = true))
        assertNull(nextReaderHint(setOf(ReaderHint.SurahName), false, hasWords = false, hasTajweed = false, rested = true))
    }
}
