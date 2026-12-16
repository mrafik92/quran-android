package io.github.mrafik92.quran

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AyahQueueTest {
    private val baqarah = Surah(2, "Al-Baqarah", "البقرة", 286)
    private val fatihah = Surah(1, "Al-Fatihah", "الفاتحة", 7)

    private fun queue(surah: Surah = baqarah, range: IntRange, repeat: Boolean = false) =
        checkNotNull(AyahQueue.of(Reciter.ALAFASY, surah, range, repeat))

    @Test
    fun playsFromTheChosenAyahToTheEndOfTheSurah() {
        val queue = queue(range = 3..286)
        assertEquals(VerseKey(2, 3), queue.current)
        assertEquals(3..286, queue.range)
        assertEquals(VerseKey(2, 4), queue.next()?.current)
    }

    @Test
    fun aQueueThatDoesNotRepeatEndsAfterItsLastAyah() {
        val last = queue(range = 3..5).next()?.next()
        assertEquals(VerseKey(2, 5), last?.current)
        assertFalse(last!!.hasNext)
        assertNull(last.next())
    }

    @Test
    fun aRepeatRangeWrapsAtBothEnds() {
        val queue = queue(range = 3..5, repeat = true)
        val last = queue.next()!!.next()!!
        assertTrue(last.hasNext)
        assertEquals(VerseKey(2, 3), last.next()?.current)
        // Previous at the start of a repeat goes round to its last ayah instead of leaving the range.
        assertEquals(VerseKey(2, 5), queue.previous()?.current)
        assertEquals(3..5, queue.previous()?.range)
    }

    @Test
    fun aSingleAyahRepeatPlaysItAgain() {
        val queue = queue(range = 255..255, repeat = true)
        assertTrue(queue.hasNext)
        assertEquals(queue, queue.next())
    }

    @Test
    fun previousAtTheStartAddsTheAyahBefore() {
        val queue = queue(range = 3..286)
        assertTrue(queue.hasPrevious)
        val previous = queue.previous()!!
        assertEquals(VerseKey(2, 2), previous.current)
        assertEquals(2..286, previous.range)
        assertEquals(0, previous.index)
        assertEquals(VerseKey(2, 3), previous.next()?.current)
    }

    @Test
    fun previousWithinTheQueueStepsBack() {
        val queue = queue(range = 3..286).next()!!.next()!!
        assertEquals(VerseKey(2, 4), queue.previous()?.current)
        assertEquals(3..286, queue.previous()?.range)
    }

    @Test
    fun theFirstAyahOfASurahHasNothingBefore() {
        val queue = queue(fatihah, 1..7)
        assertFalse(queue.hasPrevious)
        assertNull(queue.previous())
    }

    @Test
    fun switchingReciterKeepsTheAyahRangeAndRepeat() {
        val queue = queue(range = 3..5, repeat = true).next()!!
        val switched = queue.copy(reciter = Reciter.HUSARY)
        assertEquals(VerseKey(2, 4), switched.current)
        assertEquals(3..5, switched.range)
        assertTrue(switched.repeat)
    }

    @Test
    fun ayatOutsideTheSurahAreLeftOut() {
        assertEquals(5..7, queue(fatihah, 5..9).range)
        assertNull(AyahQueue.of(Reciter.ALAFASY, fatihah, 8..9, repeat = false))
    }

    @Test
    fun eachAyahHasItsReciterHostsUrl() {
        assertEquals("https://mirrors.quranicaudio.com/everyayah/Alafasy_128kbps/002003.mp3", Reciter.ALAFASY.url(VerseKey(2, 3)))
        assertEquals(
            "https://everyayah.com/data/MaherAlMuaiqly128kbps/002003.mp3", Reciter.MUAIQLY.url(VerseKey(2, 3))
        )
    }
}
