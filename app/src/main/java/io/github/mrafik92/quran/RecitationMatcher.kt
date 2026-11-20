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

// Harakat, the dagger alif, Quranic annotation marks, tatweel and the joiners and spaces the text uses.
private val RecitationMarks = Regex("[ً-ٰٟۖ-ۭـ​-‏  ]")

/**
 * A word's consonant skeleton, so Tanzil's Uthmani spelling and the recognizer's standard spelling compare
 * equal: no vowel marks, one form of each letter, and no alif or hamza, which the two spellings write differently.
 */
internal fun recitationSkeleton(word: String): String = buildString {
    for (letter in word.replace(RecitationMarks, "")) {
        when (letter) {
            'ٱ', 'أ', 'إ', 'آ', 'ٲ', 'ٳ', 'ا', 'ء', 'ئ' -> Unit
            'ى', 'ی' -> append('ي')
            'ؤ' -> append('و')
            'ة' -> append('ه')
            else -> if (letter.isLetter()) append(letter)
        }
    }
}

/** Whether two skeletons are the same word, allowing for a letter or two the recognizer gets wrong. */
internal fun sameRecitedWord(a: String, b: String): Boolean {
    if (a == b) return true
    val shorter = minOf(a.length, b.length)
    // At the end of a piece the recognizer sometimes adds an ending, such as ـون, to a word heard correctly.
    if (shorter >= 4 && maxOf(a.length, b.length) - shorter <= 2 && (a.startsWith(b) || b.startsWith(a))) return true
    val allowed = when {
        shorter >= 6 -> 2
        shorter >= 3 -> 1
        else -> return false
    }
    return editDistance(a, b) <= allowed
}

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
 * - Words said in place of the expected ones count as wrong only when the recognizer was confident about one of
 *   them, since its own mishearings are rarely confident.
 * - A single word missing where a piece of speech begins is let through, since the recognizer often drops one there.
 *
 * Heard words that can't be decided yet, at the end of a piece, are kept for the next piece.
 */
internal class RecitationTracker(private val expected: List<ExpectedWord>, start: Int = 0) {
    private val targets = expected.map { recitationSkeleton(it.text) }
    private var pending = emptyList<Pair<HeardWord, String>>()

    /** Index of the next expected word. */
    var cursor = start
        private set

    val finished get() = cursor >= expected.size

    fun hear(piece: List<HeardWord>): List<RecitationEvent> {
        val fresh = piece.map { it to recitationSkeleton(it.text) }.filter { it.second.isNotEmpty() }
        val heard = pending + fresh
        val pieceStart = pending.size
        val events = mutableListOf<RecitationEvent>()
        // Heard words in place of the next expected one, which may turn out to be a wrong word or words.
        val stray = mutableListOf<HeardWord>()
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
            if (((cursor - RepeatWindow).coerceAtLeast(0) until cursor).any { match(it, heard, i) != null }) {
                i++
                continue
            }
            // Undecided until more is heard: the word might be the start of a skip or a wrong word.
            if (heard.size - i < 2) break
            val skip = (1..MaxSkip).firstOrNull { distance ->
                val ahead = match(cursor + distance, heard, i) ?: return@firstOrNull false
                // A longer jump needs more of what follows to match before words are counted as missed.
                confirms(cursor + distance + ahead.first, heard, i + ahead.second, if (distance <= 2) 1 else 2)
            }
            if (skip != null) {
                val said = stray.joinToString(" ") { it.text }
                val confident = stray.any { it.confidence >= ConfidentWord }
                val lenient = stray.isEmpty() && i == pieceStart && skip == 1
                repeat(skip) {
                    val ref = expected[cursor + it].ref
                    events += when {
                        stray.isEmpty() && !lenient -> RecitationEvent.Missed(ref)
                        confident -> RecitationEvent.Wrong(ref, said)
                        else -> RecitationEvent.Recited(ref)
                    }
                }
                cursor += skip
                stray.clear()
                continue
            }
            if (confirms(cursor + 1, heard, i + 1, 1)) {
                stray += heard[i].first
                val ref = expected[cursor].ref
                events += if (stray.any { it.confidence >= ConfidentWord }) {
                    RecitationEvent.Wrong(ref, stray.joinToString(" ") { it.text })
                } else {
                    RecitationEvent.Recited(ref)
                }
                cursor++
                i++
                stray.clear()
                continue
            }
            stray += heard[i].first
            i++
        }
        pending = if (finished) emptyList() else heard.drop(i).takeLast(MaxPending)
        return events
    }

    /** How many expected and heard words match at [e] and [h], allowing for words the recognizer joins or splits. */
    private fun match(e: Int, heard: List<Pair<HeardWord, String>>, h: Int): Pair<Int, Int>? {
        if (e >= targets.size || h >= heard.size) return null
        val word = heard[h].second
        return when {
            sameRecitedWord(targets[e], word) -> 1 to 1
            e + 1 < targets.size && sameRecitedWord(targets[e] + targets[e + 1], word) -> 2 to 1
            h + 1 < heard.size && sameRecitedWord(targets[e], word + heard[h + 1].second) -> 1 to 2
            // The recognizer can also put the space between two words in the wrong place.
            e + 1 < targets.size && h + 1 < heard.size &&
                sameRecitedWord(targets[e] + targets[e + 1], word + heard[h + 1].second) -> 2 to 2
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
        const val ConfidentWord = 0.8f
    }
}
