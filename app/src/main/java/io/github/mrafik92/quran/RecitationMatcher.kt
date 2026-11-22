package io.github.mrafik92.quran

/** A word the recognizer heard, with the lowest probability among its tokens. */
internal data class HeardWord(val text: String, val confidence: Float)

/** A word the reciter is expected to say, with its Tanzil spelling. */
internal data class ExpectedWord(val ref: WordRef, val text: String)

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

/**
 * A word's consonant skeleton, so Tanzil's Uthmani spelling and the recognizer's standard spelling compare
 * equal: no vowel marks, one form of each letter, and no alif or hamza, which the two spellings write differently.
 */
internal fun recitationSkeleton(word: String): String = buildString {
    // Uthmani writes a long a inside a word as ى with a dagger alif, where the standard spelling writes ا.
    for (letter in word.replace(MedialAlifMaqsura, "").replace(RecitationMarks, "")) {
        when (letter) {
            'ٱ', 'أ', 'إ', 'آ', 'ٲ', 'ٳ', 'ا', 'ء', 'ئ' -> Unit
            'ى', 'ی' -> append('ي')
            'ؤ' -> append('و')
            'ة' -> append('ه')
            else -> if (letter.isLetter()) append(letter)
        }
    }
}

/**
 * Whether two skeletons are the same word, allowing for a letter the recognizer gets wrong in a long word.
 * Short words must match exactly, and long words can't swap their first letter, because a one-letter slip such
 * as تعلمون for يعلمون is a common mistake in recitation. Near misses are judged by the recognizer's confidence
 * instead, in [RecitationTracker].
 */
internal fun sameRecitedWord(a: String, b: String): Boolean {
    if (a == b) return true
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

/** Whether [heard] is [word] with up to two letters added at the end, as the recognizer does at a pause. */
private fun extendsWord(heard: String, word: String) =
    word.length >= 4 && heard.length - word.length in 1..2 && heard.startsWith(word)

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
 * - Words said in place of the expected ones count as wrong when the recognizer was fairly sure of them. When
 *   they are close to the expected words, such as one letter apart, it must be very sure, since a near miss is
 *   usually the recognizer blurring the right word.
 * - A single word missing where a piece of speech begins is let through, since the recognizer often drops one there.
 *
 * Heard words that can't be decided yet, at the end of a piece, are kept for the next piece, unless the reciter
 * paused there. A reciter who stops after a word wants to know at once whether it was right.
 */
internal class RecitationTracker private constructor(
    private val expected: List<ExpectedWord>,
    private val targets: List<String>,
    start: Int,
    private var pending: List<Pair<HeardWord, String>>
) {
    constructor(expected: List<ExpectedWord>, start: Int = 0) :
        this(expected, expected.map { recitationSkeleton(it.text) }, start, emptyList())

    /** Index of the next expected word. */
    var cursor = start
        private set

    val finished get() = cursor >= expected.size

    /** Continues from [index], after the reciter revealed words by hand. Words heard before then are dropped. */
    fun moveTo(index: Int) {
        if (index != cursor) pending = emptyList()
        cursor = index.coerceIn(0, expected.size)
    }

    /**
     * The words a piece of speech still being spoken would reveal, without deciding anything. Only the recited
     * words up to the first possible mistake are returned, since a mistake is flagged only once the whole piece
     * has been heard.
     */
    fun preview(piece: List<HeardWord>): List<WordRef> =
        RecitationTracker(expected, targets, cursor, pending).hear(piece, paused = false)
            .takeWhile { it is RecitationEvent.Recited }.map { it.word }

    /**
     * Follows the reciter through a piece of speech. When the reciter [paused] after it, a last word that is not
     * the expected one is decided now: a word a little further on is a skip, and anything else is judged as said
     * in place of the expected word.
     */
    fun hear(piece: List<HeardWord>, paused: Boolean = true): List<RecitationEvent> {
        val fresh = piece.map { it to recitationSkeleton(it.text) }.filter { it.second.isNotEmpty() }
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
            if (repeats(heard, i)) {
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
                    if (!wrong(stray + heard[i], 1, SureAtPause)) break
                    stray += heard[i]
                    events += judge(stray, 1)
                    cursor++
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
            val skip = (1..MaxSkip).firstOrNull { distance ->
                val ahead = match(cursor + distance, heard, i) ?: return@firstOrNull false
                // A longer jump needs more of what follows to match before words are counted as missed.
                confirms(cursor + distance + ahead.first, heard, i + ahead.second, if (distance <= 2) 1 else 2)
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
        pending = if (finished) emptyList() else heard.drop(i).takeLast(MaxPending)
        return events
    }

    /** Decides the [count] expected words from the cursor, which the reciter said as [stray] instead. */
    private fun judge(stray: List<Pair<HeardWord, String>>, count: Int): List<RecitationEvent> {
        val wrong = wrong(stray, count, SureOfWrongWord)
        val text = stray.joinToString(" ") { it.first.text }
        return (cursor until cursor + count).map { index ->
            val ref = expected[index].ref
            if (wrong) RecitationEvent.Wrong(ref, text) else RecitationEvent.Recited(ref)
        }
    }

    /**
     * Whether [stray] was said in place of the [count] expected words from the cursor. A near miss counts only
     * when the recognizer was sure of every word, and anything else when it was at least [sure] of one of them.
     */
    private fun wrong(stray: List<Pair<HeardWord, String>>, count: Int, sure: Float): Boolean {
        val said = stray.joinToString("") { it.second }
        val target = (cursor until cursor + count).joinToString("") { targets[it] }
        return if (recitedSimilarity(said, target) >= NearMiss) {
            stray.minOf { it.first.confidence } >= SureOfNearMiss
        } else {
            stray.maxOf { it.first.confidence } >= sure
        }
    }

    /**
     * Whether the heard word at [h] repeats one just recited. A short word such as و or من also needs the word
     * after it to repeat, since it occurs so often that matching it alone says little.
     */
    private fun repeats(heard: List<Pair<HeardWord, String>>, h: Int): Boolean =
        ((cursor - RepeatWindow).coerceAtLeast(0) until cursor).any { e ->
            val found = match(e, heard, h) ?: return@any false
            heard[h].second.length >= 4 || match(e + found.first, heard, h + found.second) != null
        }

    /** Indexes of heard words that end a piece of speech, where the recognizer sometimes adds an ending. */
    private var pieceEnds = emptySet<Int>()

    /** How many expected and heard words match at [e] and [h], allowing for words the recognizer joins or splits. */
    private fun match(e: Int, heard: List<Pair<HeardWord, String>>, h: Int): Pair<Int, Int>? {
        if (e >= targets.size || h >= heard.size) return null
        val word = heard[h].second
        val next = targets.getOrNull(e + 1)
        val following = heard.getOrNull(h + 1)?.second
        return when {
            sameRecitedWord(targets[e], word) -> 1 to 1
            h in pieceEnds && extendsWord(word, targets[e]) -> 1 to 1
            next != null && joined(targets[e], next, word) -> 2 to 1
            following != null && joined(word, following, targets[e]) -> 1 to 2
            // The recognizer can also put the space between two words in the wrong place.
            next != null && following != null &&
                sameRecitedWord(targets[e] + next, word + following) -> 2 to 2
            else -> null
        }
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
        const val RepeatWindow = 12
        const val MaxPending = 3
        /** Heard words this alike to the expected ones are a near miss. */
        const val NearMiss = 0.5f
        const val SureOfNearMiss = 0.85f
        const val SureOfWrongWord = 0.5f
        /** The recognizer often blurs the last word before a pause, so a word judged there needs more confidence. */
        const val SureAtPause = 0.7f
    }
}

/**
 * The words a reciter is expected to say from [from] to the end of its surah, with Tanzil's spellings. Tanzil's
 * words line up one to one with the Madani page's word positions, except in 37:130, where the page writes
 * إِلْ يَاسِينَ as one word.
 */
internal fun recitationWords(quran: Quran, from: WordRef): List<ExpectedWord> {
    val verses = quran.verses.getValue(from.key.surah)
    return verses.drop(from.key.ayah - 1).flatMap { verse ->
        val words = verse.text.split(' ').filter { it.isNotEmpty() && !isStandaloneMark(it) }
        val joined = if (verse.key == VerseKey(37, 130)) words.dropLast(2) + words.takeLast(2).joinToString(" ") else words
        joined.mapIndexed { index, text -> ExpectedWord(WordRef(verse.key, index + 1), text) }
    }.dropWhile { it.ref.key == from.key && it.ref.position < from.position }
}
