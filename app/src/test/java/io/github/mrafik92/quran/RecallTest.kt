package io.github.mrafik92.quran

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RecallTest {
    private val ayah5 = VerseKey(2, 5)
    private val ayah6 = VerseKey(2, 6)
    private val order = listOf(
        WordRef(ayah5, 1), WordRef(ayah5, 2), WordRef(ayah5, 3),
        WordRef(ayah6, 1), WordRef(ayah6, 2)
    )

    private fun practice(revealed: Set<WordRef> = emptySet()): Pair<RecallPractice, () -> Set<WordRef>> {
        var current = revealed
        return RecallPractice(revealed, tapReveals = true) { current = it } to { current }
    }

    @Test
    fun revealsWordsInReadingOrder() {
        var revealed = emptySet<WordRef>()
        repeat(4) {
            RecallPractice(revealed, tapReveals = true) { revealed = it }.revealNext(order)
        }
        assertEquals(order.take(4).toSet(), revealed)
        assertEquals(WordRef(ayah6, 2), nextHiddenWord(order, revealed))
    }

    @Test
    fun nothingLeftToRevealOnAFullyShownPage() {
        assertNull(nextHiddenWord(order, order.toSet()))
        val (practice, result) = practice(order.toSet())
        practice.revealNext(order)
        practice.revealAyah(order)
        assertEquals(order.toSet(), result())
    }

    @Test
    fun revealsTheRestOfTheCurrentAyahOnly() {
        val (practice, result) = practice(setOf(WordRef(ayah5, 1)))
        practice.revealAyah(order)
        assertEquals(order.take(3).toSet(), result())
    }

    @Test
    fun restOfAyahFollowsTheNextHiddenWordIntoTheNextAyah() {
        assertEquals(listOf(WordRef(ayah6, 1), WordRef(ayah6, 2)), restOfAyah(order, order.take(3).toSet()))
    }

    @Test
    fun anAyahContinuingOnTheNextPageRevealsOnlyThisPagesWords() {
        // Page 49 starts at 2:283, so 2:282 ends on page 48 and its later words are not in this page's order.
        val page = listOf(WordRef(VerseKey(2, 282), 1), WordRef(VerseKey(2, 282), 2))
        val next = listOf(WordRef(VerseKey(2, 282), 3), WordRef(VerseKey(2, 283), 1))
        val (practice, result) = practice()
        practice.revealAyah(page)
        assertEquals(page.toSet(), result())
        assertEquals(WordRef(VerseKey(2, 282), 3), nextHiddenWord(next, result()))
    }

    @Test
    fun practiceStartsFromTheChosenAyahOnAPageWithTwoSurahs() {
        // Page 604 ends al-Falaq and holds an-Nas. Choosing 114:1 leaves al-Falaq hidden.
        val falaq = WordRef(VerseKey(113, 5), 1)
        val nas = WordRef(VerseKey(114, 1), 1)
        val page = listOf(falaq, WordRef(VerseKey(113, 5), 2), nas, WordRef(VerseKey(114, 1), 2))
        var revealed = emptySet<WordRef>()
        val practice = RecallPractice(revealed, tapReveals = true, startAyah = VerseKey(114, 1)) { revealed = it }
        assertEquals(nas, practice.nextHidden(page))
        practice.revealAyah(page)
        assertEquals(setOf(nas, WordRef(VerseKey(114, 1), 2)), revealed)
        // A start on another page leaves this page's words in order.
        assertEquals(falaq, RecallPractice(emptySet(), tapReveals = true, startAyah = VerseKey(2, 1)) {}.nextHidden(page))
    }

    @Test
    fun hideAgainResetsOnlyThisPage() {
        val elsewhere = WordRef(VerseKey(3, 1), 1)
        val (practice, result) = practice(order.toSet() + elsewhere)
        practice.hideAgain(order)
        assertEquals(setOf(elsewhere), result())
    }

    @Test
    fun wordReferencesRoundTripThroughTheirSavedForm() {
        val word = WordRef(VerseKey(114, 6), 4)
        assertEquals(word, WordRef.parse(word.toString()))
        assertNull(WordRef.parse("114:6"))
        assertNull(WordRef.parse("114:6:x"))
    }

    @Test
    fun textPageOrderSkipsStandaloneMarksAndKeepsPauseMarksWithTheirWord() {
        val verse = Verse(VerseKey(7, 206), "يُسَبِّحُونَهُۥ وَلَهُۥ يَسْجُدُونَ ۩")
        assertEquals((1..3).map { WordRef(verse.key, it) }, fallbackRecallOrder(listOf(verse)))
        val paused = Verse(VerseKey(2, 2), "ذَٰلِكَ ٱلْكِتَٰبُ لَا رَيْبَ ۛ فِيهِ ۛ هُدًى")
        assertEquals(6, fallbackRecallOrder(listOf(paused)).size)
    }
}
