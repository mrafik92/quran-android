package io.github.mrafik92.quran

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RecitationMatcherTest {
    private val verses = File("src/main/assets/quran-uthmani.txt").readLines()
        .filter { it.firstOrNull()?.isDigit() == true }
        .map(Verse::fromTanzilLine)
        .associateBy { it.key }
    private val lexicon = recitationLexicon(verses.values)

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
        val tracker = RecitationTracker(words, lexicon)
        return tracker to pieces.flatMap { tracker.hear(it) }
    }

    private fun heard(text: String, confidence: Float = 1f) = text.split(' ').map { HeardWord(it, confidence) }

    @Test
    fun uthmaniAndStandardSpellingsShareASkeleton() {
        listOf(
            "ٱلرَّحْمَـٰنِ" to "الرَّحْمَنِ", "ٱلْعَـٰلَمِينَ" to "الْعَالَمِينَ", "ٱلصِّرَٰطَ" to "الصِّرَاطَ",
            "ٱلسَّمَـٰوَٰتِ" to "السَّمَاوَاتِ", "شَىْءٍ" to "شَيْءٍ", "لَهُۥ" to "لَهُ", "إِلَـٰهَ" to "إِلَهَ",
            "يَـُٔودُهُۥ" to "يَأُودُهُ", "إِحْدَىٰهُمَا" to "إِحْدَاهُمَا",
            "وَزَكَوٰةً" to "وَزَكَاةً", "ٱلصَّلَوٰةَ" to "الصَّلَاةَ", "ٱلْحَيَوٰةِ" to "الْحَيَاةِ", "ٱلَّيْلِ" to "اللَّيْلِ",
            "إِبْرَٰهِـۧمَ" to "إِبْرَاهِيمَ", "دَاوُۥدَ" to "دَاوُودَ", "يُحْىِۦ" to "يُحْيِي", "ٱلرُّءْيَا" to "الرُّؤْيَا",
            "بَصْۜطَةً" to "بَسْطَةً", "نُـۨجِى" to "نُنْجِي"
        ).forEach { (uthmani, standard) ->
            assertEquals(uthmani, recitationSkeleton(uthmani), recitationSkeleton(standard))
        }
    }

    @Test
    fun normalizingSpellingsKeepsDifferentWordsApart() {
        assertNotEquals(recitationSkeleton("ٱللَّهُ"), recitationSkeleton("لَهُ"))
        assertTrue("و of السماوات is a letter", 'و' in recitationSkeleton("ٱلسَّمَـٰوَٰتِ"))
        assertNotEquals(recitationSkeleton("فَبِأَىِّ"), recitationSkeleton("فَبِ"))
    }

    @Test
    fun theStandardSpellingOfZakahCountsAsRecited() {
        // From a phone: وَزَكَاةً said six times stayed undecided against Uthmani's وَزَكَوٰةً.
        val words = expected(VerseKey(19, 13)).drop(3)
        val (tracker, events) = track(words, listOf(heard("وَزَكَاةً", 0.66f)))
        assertEquals(listOf<RecitationEvent>(RecitationEvent.Recited(WordRef(VerseKey(19, 13), 4))), events)
        assertEquals(1, tracker.cursor)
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
        assertTrue("False flags $allFlags", allFlags.isEmpty())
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
    fun aSureWordOfTheQuranOneLetterFromALongWordIsWrong() {
        // 102:5 كَلَّا لَوْ تَعْلَمُونَ, said with تُكَلِّمُونَ, which is a word of 23:108.
        val words = expected(VerseKey(102, 5))
        fun flags(slip: List<HeardWord>) =
            track(words, listOf(heard("كَلَّا لَوْ") + slip + heard("عِلْمَ الْيَقِينِ"))).second.filterNot { it is RecitationEvent.Recited }
        assertEquals(listOf(RecitationEvent.Wrong(WordRef(VerseKey(102, 5), 3), "تُكَلِّمُونَ")), flags(heard("تُكَلِّمُونَ")))
        assertTrue(flags(heard("تُكَلِّمُونَ", 0.8f)).isEmpty())
        // A letter off that makes no word is the recognizer blurring the right one.
        assertTrue(flags(heard("تَعْلَمُولَ")).isEmpty())
    }

    @Test
    fun aSlipInAShortWordIsNotHiddenByTheRightWordAfterIt() {
        // 1:4 مَـٰلِكِ يَوْمِ ٱلدِّينِ: مَعَكَ and يَوْمِ together are one letter from the two expected words.
        val (_, events) = track(expected(VerseKey(1, 4)), listOf(heard("مَعَكَ يَوْمِ الدِّينِ")))
        assertEquals(listOf(RecitationEvent.Wrong(WordRef(VerseKey(1, 4), 1), "مَعَكَ")), events.filterNot { it is RecitationEvent.Recited })
    }

    @Test
    fun lettersThatSoundAlikeAreTheSameWord() {
        // From a phone: بِقُوَّةٍ said six times was heard as بِكُوَةٍ and stayed hidden, and ذِكْرُ was heard as زِكْرُ.
        val (strength, events) = track(expected(VerseKey(19, 12)).drop(1), listOf(heard("خُذِ الْكِتَابَ") + heard("بِكُوَةٍ", 0.77f)))
        assertTrue(events.toString(), events.all { it is RecitationEvent.Recited })
        assertEquals(3, strength.cursor)
        val (_, mention) = track(expected(VerseKey(19, 2)), listOf(heard("زِكْرُ", 0.97f) + heard("رَحْمَتِ رَبِّكَ")))
        assertEquals(3, mention.count { it is RecitationEvent.Recited })
    }

    @Test
    fun theGuideHoldsTheWordsAroundTheReciter() {
        val words = expected(VerseKey(2, 255))
        val tracker = RecitationTracker(words, lexicon)
        assertEquals(0, tracker.guide().next)
        assertEquals(recitationSkeleton(words[0].text), tracker.guide().skeletons.first())
        tracker.moveTo(20)
        val guide = tracker.guide()
        assertEquals(recitationSkeleton(words[20].text), guide.skeletons[guide.next])
        assertEquals(recitationSkeleton(words.last().text), guide.skeletons.last())
    }

    @Test
    fun aWrongWordAfterAGarbledOneIsFlaggedAtThePause() {
        // From a phone, 18:2 أَجْرًا حَسَنًا said with جميلا: أجرا was garbled, and the wrong word waited for ever.
        val words = expected(VerseKey(18, 2)).drop(11)
        val tracker = RecitationTracker(words, lexicon)
        assertEquals(2, tracker.hear(heard("أَنَّ", 0.98f) + heard("لَهُمْ", 0.72f) + heard("أَشْرِكُمْ", 0.01f)).size)
        val events = tracker.hear(heard("جَمِيلًا", 0.84f))
        assertEquals(listOf(RecitationEvent.Recited(words[2].ref), RecitationEvent.Wrong(words[3].ref, "جَمِيلًا")), events)
    }

    @Test
    fun anEndingThatMakesAnotherWordIsWrong() {
        // From a phone, 18:5 تَخْرُجُ said as تخرجون before a pause, which is no drawn-out vowel.
        val words = expected(VerseKey(18, 5)).drop(7)
        val (_, events) = track(words, listOf(heard("كَبُرَتْ كَلِمَةً") + heard("تَخْرُجُونَ", 0.99f)))
        assertEquals(RecitationEvent.Wrong(words[2].ref, "تَخْرُجُونَ"), events.last())
        // حسنة for حسنا is the recognizer's ending.
        val good = track(expected(VerseKey(18, 2)).drop(13), listOf(heard("أَجْرًا") + heard("حَسَنَةٌ", 0.45f)))
        assertTrue(good.second.toString(), good.second.size == 2 && good.second.all { it is RecitationEvent.Recited })
    }

    @Test
    fun aDifferentWordNeedsOnlyFairConfidence() {
        val words = expected(VerseKey(1, 4))
        val (_, events) = track(words, listOf(heard("مَالِكِ") + heard("يَوْمَ", 1f) + heard("الْقِيَامَةِ", 0.75f) + heard("إِيَّاكَ")))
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
        val tracker = RecitationTracker(words, lexicon)
        assertEquals(2, tracker.hear(heard("قُلْ هُوَ أَحَدٌ"), paused = false).size)
        // أَحَدٌ could be a skip of ٱللَّهُ or a wrong word until the next piece shows where the reciter went.
        val next = tracker.hear(heard("اللَّهُ الصَّمَدُ"))
        assertEquals(RecitationEvent.Missed(WordRef(VerseKey(112, 1), 3)), next.first())
        assertTrue(tracker.finished)

        val paused = RecitationTracker(words, lexicon).hear(heard("قُلْ هُوَ أَحَدٌ"))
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
    fun aFinishedAyahDoesNotFlagTheStartOfTheNextOne() {
        // From a phone: previews show all of 19:7, then the finished piece is heard from where it began.
        val words = expected(VerseKey(19, 7), VerseKey(19, 8))
        val tracker = RecitationTracker(words, lexicon)
        val ayah = heard("يَا زَكَرِيَّا إِنَّا نُبَشِّرُكَ بِغُلَامٍ اسْمُهُ يَحْيَى لَمْ نَجْعَلْ لَهُ مِنْ قَبْلُ سَمِيًّا")
        assertTrue(tracker.preview(ayah).isEmpty())
        assertEquals(12, tracker.preview(ayah).size)
        assertEquals(0, tracker.cursor)
        val events = tracker.hear(ayah)
        assertTrue(events.toString(), events.all { it is RecitationEvent.Recited })
        assertEquals(WordRef(VerseKey(19, 8), 1), words[tracker.cursor].ref)
        // Saying the ayah's last word again is a repetition, not a wrong start of the next ayah.
        assertTrue(tracker.hear(heard("سَمِيًّا")).isEmpty())
    }

    @Test
    fun aPreviewRevealsOnlyWordsTheRecognizerHasSettledOn() {
        val tracker = RecitationTracker(expected(VerseKey(112, 1)), lexicon)
        assertTrue(tracker.preview(heard("قُلْ هُوَ")).isEmpty())
        assertEquals(listOf(WordRef(VerseKey(112, 1), 1)), tracker.preview(heard("قُلْ هَلْ اللَّهُ")))
    }

    @Test
    fun aGarbledStretchIsLetThroughOnceTheReciterIsFoundAgain() {
        // From a phone in a noisy room, reciting 2:1-2 correctly.
        val words = expected(VerseKey(2, 1), VerseKey(2, 2), VerseKey(2, 3))
        val tracker = RecitationTracker(words, lexicon)
        val first = tracker.hear(
            heard("الر", 0.55f) + heard("كِتَابُنَا", 0.6f) + heard("رَيْبَ فِيهِ")
        )
        val second = tracker.hear(heard("هُدَمْكِ", 0.62f) + heard("مُسْلِمِينَ") + heard("الَّذِينَ يُؤْمِنُونَ"))
        assertTrue((first + second).toString(), (first + second).all { it is RecitationEvent.Recited })
        assertEquals(WordRef(VerseKey(2, 3), 3), words[tracker.cursor].ref)
    }

    @Test
    fun startingAnAyahFromItsSecondHalfMissesTheFirstHalf() {
        // From a phone: after 19:16 the reciter said only فَأَرْسَلْنَا إِلَيْهَا رُوحَنَا of 19:17.
        val words = expected(VerseKey(19, 16), VerseKey(19, 17)).drop(9)
        val tracker = RecitationTracker(words, lexicon)
        tracker.hear(heard("شُرْكِيَةً", 0.72f))
        tracker.hear(heard("سَرْتِيَا", 0.78f))
        tracker.hear(heard("فَاقْيَمْ", 0.37f))
        val events = tracker.hear(heard("فَأَرْسَلْنَ", 0.7f) + heard("إِلَيْهَا", 0.68f) + heard("رُوحَنَا"))
        val missed = events.filterIsInstance<RecitationEvent.Missed>().map { it.word.position }
        assertEquals(listOf(2, 3, 4), missed)
        assertEquals(RecitationEvent.Recited(WordRef(VerseKey(19, 17), 5)), events[events.size - 3])
    }

    @Test
    fun aClippedOrPaddedWordIsNotWrong() {
        // From a phone: قَالَ heard as ك, then رَبِّ as رَبِّي, each before a pause.
        val words = expected(VerseKey(19, 8))
        val tracker = RecitationTracker(words, lexicon)
        assertTrue(tracker.hear(heard("ك", 0.82f)).isEmpty())
        val events = tracker.hear(heard("رَبِّ أَنَّى يَكُونُ"))
        assertTrue(events.toString(), events.all { it is RecitationEvent.Recited })
        val padded = RecitationTracker(words.drop(1), lexicon).hear(heard("رَبِّي") + heard("أَنَّى يَكُونُ"))
        assertTrue(padded.toString(), padded.none { it is RecitationEvent.Wrong })
    }

    @Test
    fun theTrackerFindsTheReciterAgainAfterLosingThemForLongerThanASkip() {
        val words = expected(VerseKey(19, 10), VerseKey(19, 11))
        val tracker = RecitationTracker(words, lexicon)
        tracker.hear(heard("كَمْرَ", 0.34f))
        tracker.hear(heard("مِنَ الْمِحْرَامِ", 0.67f))
        assertEquals(WordRef(VerseKey(19, 11), 6), words[tracker.cursor].ref)
    }

    @Test
    fun theDebugRecordShowsWhatEachPieceDecided() {
        val words = expected(VerseKey(112, 1))
        val events = listOf(
            RecitationEvent.Recited(words[0].ref),
            RecitationEvent.Missed(words[1].ref),
            RecitationEvent.Wrong(words[2].ref, "كَبِيرٌ")
        )
        val piece = debugPiece(3, heard("قُلْ كَبِيرٌ"), events, words.associateBy { it.ref }, RecognitionTiming(2f, 0.1f))
        assertEquals(1, piece.recited)
        assertEquals(listOf(words[1].text), piece.missed)
        assertEquals(listOf(words[2].text to "كَبِيرٌ"), piece.wrong)
    }

    @Test
    fun aRecognizerLoopIsIgnored() {
        val words = expected(VerseKey(19, 10))
        val tracker = RecitationTracker(words, lexicon)
        val events = tracker.hear(heard("قَالَ رَبِّ") + List(30) { HeardWord("لَا", 0.45f) })
        assertEquals(2, events.size)
        assertTrue(events.all { it is RecitationEvent.Recited })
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
