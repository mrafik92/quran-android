package io.github.mrafik92.quran

/** A word the recognizer heard, with the lowest probability among its tokens. */
internal data class HeardWord(val text: String, val confidence: Float)

/** A word the reciter is expected to say, with its Tanzil spelling. */
internal data class ExpectedWord(val ref: WordRef, val text: String)

/**
 * The words around the reciter's place that guide the recognizer: their [skeletons], and the index among them of
 * the [next] word to say. The words before it let the recognizer hear a repetition.
 */
internal class RecitationGuide(val skeletons: List<String>, val next: Int) {
    companion object {
        val None = RecitationGuide(emptyList(), 0)
    }
}

/** What the tracker decided about an expected word. Every event reveals the word. */
internal sealed interface RecitationEvent {
    val word: WordRef

    data class Recited(override val word: WordRef) : RecitationEvent
    /** The reciter moved past the word without saying it. */
    data class Missed(override val word: WordRef) : RecitationEvent
    /** The reciter clearly said [heard] in the word's place. */
    data class Wrong(override val word: WordRef, val heard: String) : RecitationEvent
}

private val MedialAlifMaqsura = Regex("""ى(?=[\u064B-\u065F]*\u0670[\u064B-\u065F\u06D6-\u06ED]*\p{L})""")

// Harakat, the dagger alif, Quranic annotation marks, tatweel and the joiners and spaces the text uses.
private val RecitationMarks = Regex("[ً-ٰٟۖ-ۭـ​-‏  ]")

// Uthmani writes the long a of صلاة, زكاة and حياة as و with a dagger alif and no vowel of its own.
private val WawForLongA = Regex("""و\u0670""")

// Uthmani seats a final hamza on و, as in يبدؤا and شركؤا, where the standard spelling writes يبدأ and شركاء.
private val FinalHamzaOnWaw = Regex("""ؤ[\u064B-\u065F\u06D6-\u06ED]*ا?[\u064B-\u065F\u06D6-\u06ED]*$""")

// The standard spelling seats the hamza of رؤيا on و, where Uthmani writes رءيا.
private val HamzaOnWawBeforeYa = Regex("""ؤ(?=[\u064B-\u065F]*ي)""")

// The standard spelling keeps both lams of الليل and اللاتي, where Uthmani writes one. الله keeps both in each.
private val DoubledDefiniteLam = Regex("""^([وفب]?[\u064B-\u0652]*[اٱ]ل[\u064B-\u0652]*)ل(?![\u064B-\u065F]*ه)""")

// A ya marked silent, as in ملإيه and نبإى, and the ى after a hamza in رأى, which Uthmani writes رءا.
private val UnwrittenYa = Regex("""[يى]\u06DF|(?<=[أءئ]\u064E)ى[\u0670\u06D6-\u06ED]*$""")

// A ص under a small sin, as in بصطة, which is read as س and written so in the standard spelling.
private val SadReadAsSin = Regex("""ص(?=[\u064B-\u0652]*\u06DC)""")

/**
 * A word's consonant skeleton, so Tanzil's Uthmani spelling and the recognizer's standard spelling compare
 * equal: no vowel marks, one form of each letter, no alif or hamza, which the two spellings write differently,
 * and one of a doubled و or ي, since Uthmani often writes the second as a small letter or leaves it out.
 */
internal fun recitationSkeleton(word: String): String {
    val spelled = word.replace(WawForLongA, "").replace(UnwrittenYa, "").replace(FinalHamzaOnWaw, "").replace(HamzaOnWawBeforeYa, "").replace(DoubledDefiniteLam, "$1")
        // The small ya of إبراهيم and the small nun of ننجي are letters the standard spelling writes in full.
        .replace('\u06E7', 'ي').replace('\u06E8', 'ن').replace(SadReadAsSin, "س")
    val letters = buildString {
        // Uthmani writes a long a inside a word as ى with a dagger alif, where the standard spelling writes ا.
        for (letter in spelled.replace(MedialAlifMaqsura, "").replace(RecitationMarks, "")) {
            when (letter) {
                'ٱ', 'أ', 'إ', 'آ', 'ٲ', 'ٳ', 'ا', 'ء', 'ئ' -> Unit
                'ى', 'ی' -> append('ي')
                'ؤ' -> append('و')
                'ة' -> append('ه')
                else -> if (letter.isLetter()) append(letter)
            }
        }
    }
    return letters.replace("وو", "و").replace("يي", "ي")
}

// Letters said close together in the mouth, each with the one it is most often heard as.
private val SoundAlikes = mapOf('ط' to 'ت', 'ض' to 'د', 'ص' to 'س', 'ث' to 'س', 'ظ' to 'ز', 'ذ' to 'ز', 'ك' to 'ق', 'ه' to 'ح', 'غ' to 'خ')

/**
 * A skeleton with letters that sound alike written as one, such as ق and ك or ذ and ز. Everyday pronunciation and
 * the recognizer both swap them, as in بكوة for بقوة, which is a matter of pronunciation and not of memory.
 */
private fun soundsAlike(skeleton: String) = String(CharArray(skeleton.length) { SoundAlikes[skeleton[it]] ?: skeleton[it] })

/**
 * Whether two skeletons are the same word, allowing for letters that sound alike, and for a letter the recognizer
 * gets wrong in a long word.
 * Short words must match exactly, and long words can't swap their first letter, because a one-letter slip such
 * as تعلمون for يعلمون is a common mistake in recitation. Near misses are judged by the recognizer's confidence
 * instead, in [RecitationTracker].
 */
internal fun sameRecitedWord(a: String, b: String): Boolean {
    if (a == b || soundsAlike(a) == soundsAlike(b)) return true
    // A swapped first letter is often a different verb form or conjunction, such as تعلمون for يعلمون or فإن
    // for وإن. A letter added in front is let through, since the recognizer often adds a و or ل there.
    if (a.length == b.length && a.first() != b.first()) return false
    val shorter = minOf(a.length, b.length)
    val allowed = when {
        shorter >= 8 -> 2
        shorter >= 5 -> 1
        else -> return false
    }
    return editDistance(a, b) <= allowed
}

/**
 * Whether [first] and [second] said as one word could be [word]. The difference must be smaller than either
 * part, so a short word such as لا can't disappear into its neighbor.
 */
private fun joined(first: String, second: String, word: String): Boolean {
    val whole = first + second
    if (!sameRecitedWord(whole, word)) return false
    return whole == word || editDistance(whole, word) < minOf(first.length, second.length)
}

/**
 * Whether [heard] is [word] with an ending the recognizer adds at a pause: a drawn-out vowel, or the ة it hears in a
 * tanwin, as in حسنة for حسنا. An ending with another letter, as in تخرجون for تخرج, is another word.
 */
private fun padded(heard: String, word: String) =
    heard.length - word.length in 1..2 && heard.startsWith(word) && heard.drop(word.length).all { it in "ويه" }

/** How alike two skeletons are, from 0 for nothing in common to 1 for the same letters. */
internal fun recitedSimilarity(a: String, b: String): Float =
    if (a.isEmpty() && b.isEmpty()) 1f else 1f - editDistance(a, b).toFloat() / maxOf(a.length, b.length)

private fun editDistance(a: String, b: String): Int {
    var previous = IntArray(b.length + 1) { it }
    for (i in 1..a.length) {
        val current = IntArray(b.length + 1)
        current[0] = i
        for (j in 1..b.length) {
            val swap = previous[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1
            current[j] = minOf(swap, previous[j] + 1, current[j - 1] + 1)
        }
        previous = current
    }
    return previous[b.length]
}

/**
 * Follows a reciter through [expected] words as the recognizer hears them, one piece of speech at a time.
 *
 * It errs toward the reciter, because flagging a correct word is worse than missing a slip:
 * - Extra words are ignored, so repeating a word or an ayah, the basmala or a filler never counts as a mistake.
 *   A heard word that matches one of the words just recited is taken as a repetition.
 * - A word is flagged only once the reciter has clearly moved on: the words after it match what was heard.
 * - Words said in place of the expected ones count as wrong only one for one, when each is a word of the Quran and
 *   the recognizer was sure of every one. A slip of memory puts another real word in a word's place, while a
 *   blurred or mispronounced word is rarely one. When they are close to the expected words, such as one letter
 *   apart, it must be very sure. A stretch it garbled is let through, but two or more words in a row with nothing
 *   heard for them are missed.
 * - A single word missing where a piece of speech begins is let through, since the recognizer often drops one there.
 *
 * Heard words that can't be decided yet, at the end of a piece, are kept for the next piece, unless the reciter
 * paused there. A reciter who stops after a word wants to know at once whether it was right.
 */
internal class RecitationTracker private constructor(
    private val expected: List<ExpectedWord>,
    private val lexicon: Set<String>,
    private val targets: List<String>,
    start: Int,
    private var pending: List<Pair<HeardWord, String>>
) {
    /** [lexicon] holds the skeleton of every word of the Quran, from [recitationLexicon]. */
    constructor(expected: List<ExpectedWord>, lexicon: Set<String>, start: Int = 0) :
        this(expected, lexicon, expected.map { recitationSkeleton(it.text) }, start, emptyList())

    /** Index of the next expected word. */
    var cursor = start
        private set

    val finished get() = cursor >= expected.size

    /** The words around the cursor for the recognizer to expect. */
    fun guide(): RecitationGuide {
        val from = (cursor - GuideBefore).coerceAtLeast(0)
        return RecitationGuide(targets.subList(from, (cursor + GuideAhead).coerceAtMost(targets.size)), cursor - from)
    }

    /** Continues from [index], after the reciter revealed words by hand. Words heard before then are dropped. */
    fun moveTo(index: Int) {
        if (index != cursor) {
            pending = emptyList()
            lastPreview = emptyList()
        }
        cursor = index.coerceIn(0, expected.size)
    }

    /** The piece's words in the last preview, to tell which words the recognizer has settled on. */
    private var lastPreview = emptyList<String>()

    /**
     * The words a piece of speech still being spoken would reveal, without deciding anything. Only words the last
     * two previews agree on count, because the recognizer revises the end of a phrase and can run ahead of the
     * reciter. Only the recited words up to the first possible mistake are returned, since a mistake is flagged
     * only once the whole piece has been heard.
     */
    fun preview(piece: List<HeardWord>): List<WordRef> {
        val words = piece.filter { recitationSkeleton(it.text).isNotEmpty() }
        val skeletons = words.map { recitationSkeleton(it.text) }
        val settled = skeletons.zip(lastPreview).takeWhile { (now, before) -> sameRecitedWord(now, before) }.size
        lastPreview = skeletons
        return RecitationTracker(expected, lexicon, targets, cursor, pending).hear(words.take(settled), paused = false)
            .takeWhile { it is RecitationEvent.Recited }.map { it.word }
    }

    /**
     * Follows the reciter through a piece of speech. When the reciter [paused] after it, a last word that is not
     * the expected one is decided now: a word a little further on is a skip, and anything else is judged as said
     * in place of the expected word.
     */
    fun hear(piece: List<HeardWord>, paused: Boolean = true): List<RecitationEvent> {
        lastPreview = emptyList()
        val fresh = withoutLoops(piece.map { it to recitationSkeleton(it.text) }.filter { it.second.isNotEmpty() })
        val heard = pending + fresh
        val pieceStart = pending.size
        pieceEnds = setOf(pieceStart - 1, heard.lastIndex)
        val events = mutableListOf<RecitationEvent>()
        // Heard words in place of the next expected one, which may turn out to be a wrong word or words.
        val stray = mutableListOf<Pair<HeardWord, String>>()
        var i = 0
        while (i < heard.size && !finished) {
            val match = match(cursor, heard, i)
            if (match != null) {
                repeat(match.first) { events += RecitationEvent.Recited(expected[cursor + it].ref) }
                cursor += match.first
                i += match.second
                stray.clear()
                continue
            }
            if (repeats(heard, i, alone = paused && i == heard.lastIndex)) {
                i++
                continue
            }
            if (heard.size - i < 2) {
                // Undecided until more is heard, since the word might be the start of a skip or a wrong word,
                // unless the reciter stopped here. A word cut short, or one the recognizer is unsure of at the
                // end of the audio, still waits.
                if (!paused || targets[cursor].startsWith(heard[i].second)) break
                val skip = (1..2).firstOrNull { match(cursor + it, heard, i) != null }
                if (skip == null) {
                    // A sure wrong word ends the wait, and a garbled word before it stands for the one before.
                    val said = stray + heard[i]
                    if (said.size > JudgedApart || cursor + said.size > targets.size) break
                    val target = targets[cursor + stray.size]
                    if (!wrongWord(heard[i], target) || (stray.isNotEmpty() && recitedSimilarity(heard[i].second, target) >= Unlike)) break
                    events += judge(said, said.size)
                    cursor += said.size
                    i++
                } else {
                    events += when {
                        stray.isNotEmpty() -> judge(stray, skip)
                        i == pieceStart && skip == 1 -> (0 until skip).map { RecitationEvent.Recited(expected[cursor + it].ref) }
                        else -> (0 until skip).map { RecitationEvent.Missed(expected[cursor + it].ref) }
                    }
                    cursor += skip
                }
                stray.clear()
                continue
            }
            val skip = (1..MaxJump).firstOrNull { distance ->
                val ahead = match(cursor + distance, heard, i) ?: return@firstOrNull false
                if (distance > MaxSkip) return@firstOrNull anchors(cursor + distance, ahead, heard, i)
                // A longer jump needs more of what follows to match before words are counted as missed, unless
                // words already heard in the gap make it the recognizer garbling them.
                val heardInGap = stray.size >= distance - 2
                confirms(cursor + distance + ahead.first, heard, i + ahead.second, if (heardInGap) 1 else 2)
            }
            if (skip != null) {
                val lenient = stray.isEmpty() && i == pieceStart && skip == 1
                events += when {
                    stray.isNotEmpty() -> judge(stray, skip)
                    lenient -> (0 until skip).map { RecitationEvent.Recited(expected[cursor + it].ref) }
                    else -> (0 until skip).map { RecitationEvent.Missed(expected[cursor + it].ref) }
                }
                cursor += skip
                stray.clear()
                continue
            }
            if (confirms(cursor + 1, heard, i + 1, 1)) {
                stray += heard[i]
                events += judge(stray, 1)
                cursor++
                i++
                stray.clear()
                continue
            }
            stray += heard[i]
            i++
        }
        // Undecided words stay, so a later match knows the reciter said something in the gap and didn't skip it.
        pending = if (finished) emptyList() else (stray + heard.drop(i)).takeLast(MaxPending)
        return events
    }

    /** Drops a word said three or more times in a row, which is the recognizer stuck in a loop. */
    private fun withoutLoops(words: List<Pair<HeardWord, String>>): List<Pair<HeardWord, String>> {
        val kept = mutableListOf<Pair<HeardWord, String>>()
        var start = 0
        for (end in 1..words.size) {
            if (end < words.size && words[end].second == words[start].second) continue
            if (end - start < 3) kept += words.subList(start, end)
            start = end
        }
        return kept
    }

    /** Decides the [count] expected words from the cursor, which the reciter said as [stray] instead. */
    private fun judge(stray: List<Pair<HeardWord, String>>, count: Int): List<RecitationEvent> {
        // Up to three words for as many expected ones are judged each on its own, so a wrong word shows beside one
        // the recognizer garbled. In a longer stretch the words can't be told apart so surely.
        if (stray.size == count && count <= JudgedApart) {
            // Beside a garbled word the recognizer also makes up words that sound like the right one, such as
            // مسلمين for للمتقين, so there a wrong word must be nothing like it. Nor is a word wrong when the two
            // together are close to the expected two, which is the recognizer putting the space in the wrong place.
            val all = wrong(stray, count)
            val together = recitedSimilarity(stray.joinToString("") { it.second }, (cursor until cursor + count).joinToString("") { targets[it] })
            return stray.mapIndexed { index, heard ->
                val ref = expected[cursor + index].ref
                val target = targets[cursor + index]
                val wrong = all || (together < NearMiss && wrongWord(heard, target) && recitedSimilarity(heard.second, target) < Unlike)
                if (wrong) RecitationEvent.Wrong(ref, heard.first.text) else RecitationEvent.Recited(ref)
            }
        }
        val text = stray.joinToString(" ") { it.first.text }
        if (wrong(stray, count)) return (cursor until cursor + count).map { RecitationEvent.Wrong(expected[it].ref, text) }
        val skipped = skippedInGap(stray, count)
        return (cursor until cursor + count).map { index ->
            val ref = expected[index].ref
            if (index in skipped) RecitationEvent.Missed(ref) else RecitationEvent.Recited(ref)
        }
    }

    /**
     * Which of the [count] expected words from the cursor the reciter left out, given the [stray] words heard before
     * they went on. A heard word accounts for the expected word it resembles, or else for the next one nothing
     * resembles, as a garbled version of it. A single word left over is the recognizer dropping it, so only two or
     * more in a row count, and none when as many words were heard as expected.
     */
    private fun skippedInGap(stray: List<Pair<HeardWord, String>>, count: Int): Set<Int> {
        // With a heard word for every expected one, nothing was left out, however garbled.
        if (stray.size >= count) return emptySet()
        val end = cursor + count
        val resembled = mutableSetOf<Int>()
        var garbled = 0
        var from = cursor
        for ((_, word) in stray) {
            // A reciter retrying a word resembles the same one again, so the search stays on it.
            val found = (from until end).firstOrNull { recitedSimilarity(word, targets[it]) >= NearMiss }
            if (found == null) {
                garbled++
            } else {
                resembled += found
                from = found
            }
        }
        val left = (cursor until end).filterNot { it in resembled }.drop(garbled).toSet()
        return left.filterTo(mutableSetOf()) { it - 1 in left || it + 1 in left }
    }

    /**
     * Whether [stray] was said in place of the [count] expected words from the cursor, word for word, with the
     * recognizer sure of each one and each a word of the Quran. A lone letter, or a word that starts the expected one,
     * pads it or differs by the ل of ال, is the recognizer clipping or padding what it heard.
     */
    private fun wrong(stray: List<Pair<HeardWord, String>>, count: Int) =
        stray.size == count && stray.withIndex().all { (index, heard) -> wrongWord(heard, targets[cursor + index]) }

    /** Whether [heard] is surely another word of the Quran than [target], and not [target] clipped or padded. */
    private fun wrongWord(heard: Pair<HeardWord, String>, target: String): Boolean {
        val word = heard.second
        if (word.length < 2 || target.startsWith(word) || padded(word, target) || word == "ل$target" || target == "ل$word") return false
        if (word !in lexicon) return false
        val sure = if (recitedSimilarity(word, target) >= NearMiss) SureOfNearMiss else SureOfWrongWord
        return heard.first.confidence >= sure
    }

    /**
     * Whether the heard word at [h] repeats one just recited. A short word such as و or من also needs the word
     * after it to repeat, since it occurs so often that matching it alone says little, unless it is [alone], the
     * last word before a pause, with nothing after it to check.
     */
    private fun repeats(heard: List<Pair<HeardWord, String>>, h: Int, alone: Boolean): Boolean =
        ((cursor - RepeatWindow).coerceAtLeast(0) until cursor).any { e ->
            val found = match(e, heard, h) ?: return@any false
            alone || heard[h].second.length >= 4 || match(e + found.first, heard, h + found.second) != null
        }

    /**
     * Whether [heard] is the expected word [target], allowing for a letter the recognizer blurs. A heard word the
     * recognizer is sure of that is another word of the Quran is taken as said.
     */
    private fun same(target: String, heard: Pair<HeardWord, String>): Boolean {
        val word = heard.second
        if (!sameRecitedWord(target, word)) return false
        return word == target || soundsAlike(word) == soundsAlike(target) || !surelyAnother(heard)
    }

    private fun surelyAnother(heard: Pair<HeardWord, String>) = heard.second in lexicon && heard.first.confidence >= SureOfNearMiss

    /** Indexes of heard words that end a piece of speech, where the recognizer sometimes adds an ending. */
    private var pieceEnds = emptySet<Int>()

    /** How many expected and heard words match at [e] and [h], allowing for words the recognizer joins or splits. */
    private fun match(e: Int, heard: List<Pair<HeardWord, String>>, h: Int): Pair<Int, Int>? {
        if (e >= targets.size || h >= heard.size) return null
        val word = heard[h].second
        val next = targets.getOrNull(e + 1)
        val following = heard.getOrNull(h + 1)?.second
        return when {
            same(targets[e], heard[h]) -> 1 to 1
            h in pieceEnds && targets[e].length >= 3 && padded(word, targets[e]) -> 1 to 1
            next != null && joined(targets[e], next, word) && (targets[e] + next == word || !surelyAnother(heard[h])) -> 2 to 1
            following != null && joined(word, following, targets[e]) -> 1 to 2
            // The recognizer can also put the space between two words in the wrong place.
            next != null && following != null && targets[e] + next == word + following -> 2 to 2
            else -> null
        }
    }

    /**
     * Whether the match of [found] words at [e] and the next word together are distinctive enough to find the
     * reciter again far ahead, after the recognizer lost them for longer than a skip.
     */
    private fun anchors(e: Int, found: Pair<Int, Int>, heard: List<Pair<HeardWord, String>>, h: Int): Boolean {
        val after = e + found.first
        val next = match(after, heard, h + found.second) ?: return false
        return (e until after + next.first).sumOf { targets[it].length } >= MinAnchorLetters
    }

    /** Whether [count] words from [e] and [h] on match, or the passage ends at [e]. */
    private fun confirms(e: Int, heard: List<Pair<HeardWord, String>>, h: Int, count: Int): Boolean {
        var expectedAt = e
        var heardAt = h
        repeat(count) {
            if (expectedAt >= targets.size) return true
            val next = match(expectedAt, heard, heardAt) ?: return false
            expectedAt += next.first
            heardAt += next.second
        }
        return true
    }

    private companion object {
        const val MaxSkip = 8
        const val MaxJump = 32
        const val MinAnchorLetters = 7
        const val RepeatWindow = 12
        const val MaxPending = 6
        const val JudgedApart = 3
        /** Words less alike than this have nothing in common but a letter or two. */
        const val Unlike = 0.34f
        const val GuideBefore = 12
        /** More words than the longest piece of speech holds. */
        const val GuideAhead = 100
        /** Heard words this alike to the expected ones are a near miss. */
        const val NearMiss = 0.5f
        const val SureOfNearMiss = 0.95f
        const val SureOfWrongWord = 0.7f
    }
}

/**
 * The words a reciter is expected to say from [from] to the end of its surah, with Tanzil's spellings. Tanzil's
 * words line up one to one with the Madani page's word positions, except in 37:130, where the page writes
 * إِلْ يَاسِينَ as one word.
 */
/** The skeleton of every word in [verses], which tells another word of the Quran from a garbled one. */
internal fun recitationLexicon(verses: Iterable<Verse>): Set<String> =
    verses.flatMapTo(HashSet()) { verse -> verse.text.split(' ').map(::recitationSkeleton) }.apply { remove("") }

internal fun recitationWords(quran: Quran, from: WordRef): List<ExpectedWord> {
    val verses = quran.verses.getValue(from.key.surah)
    return verses.drop(from.key.ayah - 1).flatMap { verse ->
        val words = verse.text.split(' ').filter { it.isNotEmpty() && !isStandaloneMark(it) }
        val joined = if (verse.key == VerseKey(37, 130)) words.dropLast(2) + words.takeLast(2).joinToString(" ") else words
        joined.mapIndexed { index, text -> ExpectedWord(WordRef(verse.key, index + 1), text) }
    }.dropWhile { it.ref.key == from.key && it.ref.position < from.position }
}
