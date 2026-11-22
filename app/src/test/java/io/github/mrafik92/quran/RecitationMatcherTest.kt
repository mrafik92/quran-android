package io.github.mrafik92.quran

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RecitationMatcherTest {
    private val verses = File("src/main/assets/quran-uthmani.txt").readLines()
        .filter { it.firstOrNull()?.isDigit() == true }
        .map(Verse::fromTanzilLine)
        .associateBy { it.key }

    /** Real recognizer output on correct recitations: reciter and ayah to its pieces of heard words. */
    private val recordings: Map<Pair<String, VerseKey>, List<List<HeardWord>>> =
        File("src/test/resources/recitation/whisper-base-everyayah.tsv").readLines()
            .filterNot { it.startsWith("#") }
            .map { it.split('\t') }
            .groupBy { (reciter, key) -> reciter to VerseKey.parse(key)!! }
            .mapValues { (_, rows) ->
                rows.groupBy { it[2].toInt() }.toSortedMap().values.map { piece ->
                    piece.map { HeardWord(it[3], it[4].toFloat()) }
                }
            }

    private fun expected(vararg keys: VerseKey) = keys.flatMap { key ->
        verses.getValue(key).text.split(' ').filter { it.isNotEmpty() && !isStandaloneMark(it) }
            .mapIndexed { index, word -> ExpectedWord(WordRef(key, index + 1), word) }
    }

    private fun track(words: List<ExpectedWord>, pieces: List<List<HeardWord>>): Pair<RecitationTracker, List<RecitationEvent>> {
        val tracker = RecitationTracker(words)
        return tracker to pieces.flatMap { tracker.hear(it) }
    }

    private fun heard(text: String, confidence: Float = 1f) = text.split(' ').map { HeardWord(it, confidence) }

    @Test
    fun uthmaniAndStandardSpellingsShareASkeleton() {
        listOf(
            "ٱلرَّحْمَـٰنِ" to "الرَّحْمَنِ", "ٱلْعَـٰلَمِينَ" to "الْعَالَمِينَ", "ٱلصِّرَٰطَ" to "الصِّرَاطَ",
            "ٱلسَّمَـٰوَٰتِ" to "السَّمَاوَاتِ", "شَىْءٍ" to "شَيْءٍ", "لَهُۥ" to "لَهُ", "إِلَـٰهَ" to "إِلَهَ",
            "يَـُٔودُهُۥ" to "يَأُودُهُ", "إِحْدَىٰهُمَا" to "إِحْدَاهُمَا"
        ).forEach { (uthmani, standard) ->
            assertEquals(uthmani, recitationSkeleton(uthmani), recitationSkeleton(standard))
        }
    }

    @Test
    fun correctRecitationsRevealAlmostEveryWordWithoutFlags() {
        val keys = listOf(1 to 1..7, 112 to 1..4, 113 to listOf(1, 5), 114 to listOf(1, 6), 2 to listOf(255, 282), 67 to listOf(1))
            .flatMap { (surah, ayat) -> ayat.map { VerseKey(surah, it) } }
        var total = 0
        var revealed = 0
        val allFlags = mutableListOf<RecitationEvent>()
        for (reciter in listOf("Alafasy_128kbps", "Husary_128kbps")) {
            for (key in keys) {
                val words = expected(key)
                val (tracker, events) = track(words, recordings.getValue(reciter to key))
                val flags = events.filterNot { it is RecitationEvent.Recited }
                if (flags.isNotEmpty()) println("$reciter $key flags $flags")
                allFlags += flags
                total += words.size
                revealed += tracker.cursor
                if (!tracker.finished) println("$reciter $key stopped at word ${tracker.cursor + 1} of ${words.size}")
            }
        }
        // The recognizer sometimes mishears a long, drawn-out ending. Those words stay hidden rather than flagged.
        println("Revealed $revealed of $total words")
        assertTrue("Revealed $revealed of $total words", revealed >= total * 0.95)
        // Both reciters' 2:282 has يُمِلَّ هُوَ heard confidently as يُمِنْ لَهُ, the one known false flag.
        val known = setOf(WordRef(VerseKey(2, 282), 47), WordRef(VerseKey(2, 282), 48))
        assertTrue("False flags $allFlags", allFlags.all { it.word in known })
    }

    @Test
    fun aSkippedWordIsMissedOnceTheReciterMovesOn() {
        val words = expected(VerseKey(112, 1), VerseKey(112, 2))
        val (_, events) = track(words, listOf(heard("قُلْ هُوَ أَحَدٌ اللَّهُ الصَّمَدُ")))
        assertEquals(listOf(RecitationEvent.Missed(WordRef(VerseKey(112, 1), 3))), events.filterIsInstance<RecitationEvent.Missed>())
        assertEquals(6, events.size)
    }

    @Test
    fun aConfidentWrongWordIsFlaggedButAnUnsureOneIsNot() {
        val words = expected(VerseKey(1, 4))
        val (_, confident) = track(words, listOf(heard("مَالِكِ يَوْمِ الْقِيَامَةِ"), heard("إِيَّاكَ")))
        assertEquals(listOf(RecitationEvent.Wrong(WordRef(VerseKey(1, 4), 3), "الْقِيَامَةِ")), confident.filterNot { it is RecitationEvent.Recited })

        val (_, unsure) = track(words, listOf(heard("مَالِكِ يَوْمِ") + heard("الْقِيَامَةِ", 0.4f) + heard("إِيَّاكَ")))
        assertTrue(unsure.all { it is RecitationEvent.Recited })
    }

    @Test
    fun aOneLetterSlipIsFlaggedOnlyWhenTheRecognizerIsSure() {
        // 2:77 أَوَلَا يَعْلَمُونَ, said with تعلمون, a common slip between similar ayat.
        val words = expected(VerseKey(2, 77))
        val sure = track(words, listOf(heard("أَوَلَا تَعْلَمُونَ أَنَّ اللَّهَ")))
        assertEquals(listOf(RecitationEvent.Wrong(WordRef(VerseKey(2, 77), 2), "تَعْلَمُونَ")), sure.second.filterNot { it is RecitationEvent.Recited })

        val unsure = track(words, listOf(heard("أَوَلَا") + heard("تَعْلَمُونَ", 0.7f) + heard("أَنَّ اللَّهَ")))
        assertTrue(unsure.second.all { it is RecitationEvent.Recited })
    }

    @Test
    fun aDifferentWordNeedsOnlyFairConfidence() {
        val words = expected(VerseKey(1, 4))
        val (_, events) = track(words, listOf(heard("مَالِكِ") + heard("يَوْمَ", 1f) + heard("الْقِيَامَةِ", 0.6f) + heard("إِيَّاكَ")))
        assertEquals(listOf(RecitationEvent.Wrong(WordRef(VerseKey(1, 4), 3), "الْقِيَامَةِ")), events.filterNot { it is RecitationEvent.Recited })
    }

    @Test
    fun repeatingWordsAndAyatIsNeverAMistake() {
        val words = expected(VerseKey(112, 1), VerseKey(112, 2), VerseKey(112, 3))
        val (tracker, events) = track(words, listOf(
            heard("قُلْ هُوَ اللَّهُ أَحَدٌ"),
            heard("قُلْ هُوَ اللَّهُ أَحَدٌ اللَّهُ الصَّمَدُ"),
            heard("الصَّمَدُ لَمْ يَلِدْ لَمْ يَلِدْ وَلَمْ يُولَدْ")
        ))
        assertTrue(events.all { it is RecitationEvent.Recited })
        assertTrue(tracker.finished)
    }

    @Test
    fun aWordHeardAtTheEndOfAPieceWaitsForTheNextPieceUnlessTheReciterPaused() {
        val words = expected(VerseKey(112, 1), VerseKey(112, 2))
        val tracker = RecitationTracker(words)
        assertEquals(2, tracker.hear(heard("قُلْ هُوَ أَحَدٌ"), paused = false).size)
        // أَحَدٌ could be a skip of ٱللَّهُ or a wrong word until the next piece shows where the reciter went.
        val next = tracker.hear(heard("اللَّهُ الصَّمَدُ"))
        assertEquals(RecitationEvent.Missed(WordRef(VerseKey(112, 1), 3)), next.first())
        assertTrue(tracker.finished)

        val paused = RecitationTracker(words).hear(heard("قُلْ هُوَ أَحَدٌ"))
        assertEquals(RecitationEvent.Missed(WordRef(VerseKey(112, 1), 3)), paused[2])
        assertEquals(RecitationEvent.Recited(WordRef(VerseKey(112, 1), 4)), paused[3])
    }

    @Test
    fun aWrongWordBeforeAPauseIsFlaggedAtOnce() {
        // A reciter who says قُلْ هُوَ اللَّهُ كَبِيرٌ and stops to check should not have to go on to see the mistake.
        val words = expected(VerseKey(112, 1), VerseKey(112, 2))
        val (_, events) = track(words, listOf(heard("قُلْ هُوَ اللَّهُ كَبِيرٌ")))
        assertEquals(listOf(RecitationEvent.Wrong(WordRef(VerseKey(112, 1), 4), "كَبِيرٌ")), events.filterNot { it is RecitationEvent.Recited })

        val slip = track(expected(VerseKey(2, 13)).drop(16), listOf(heard("وَلَكِنْ لَا تَعْلَمُونَ")))
        assertEquals(listOf(RecitationEvent.Wrong(WordRef(VerseKey(2, 13), 19), "تَعْلَمُونَ")), slip.second.filterNot { it is RecitationEvent.Recited })
    }

    @Test
    fun aWordCutShortOrUnsureBeforeAPauseWaits() {
        val words = expected(VerseKey(1, 7))
        val (cut, cutEvents) = track(words, listOf(heard("صِرَاطَ الَّذِينَ أَنْعَمْتَ عَلَيْهِمْ غَيْرِ الْمَغْ")))
        assertEquals(5, cutEvents.size)
        assertEquals(5, cut.cursor)
        val (unsure, unsureEvents) = track(words, listOf(heard("صِرَاطَ الَّذِينَ أَنْعَمْتَ عَلَيْهِمْ غَيْرِ") + heard("الم", 0.5f)))
        assertTrue(unsureEvents.all { it is RecitationEvent.Recited })
        assertEquals(5, unsure.cursor)
    }
}
