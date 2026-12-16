package io.github.mrafik92.quran

import androidx.compose.runtime.Composable
import androidx.compose.runtime.saveable.Saver

/** How a word was revealed during recitation, when not simply recited. */
enum class WordMark { Missed, Wrong, Prompted }

enum class RecitationState { Idle, Preparing, Listening }

val MadaniWord.ref get() = WordRef(key, position)

/** The page's words in reading order, leaving out the ayah numbers, which always stay visible. */
fun MadaniPage.recallOrder(): List<WordRef> =
    lines.filterIsInstance<MadaniLine.Text>().flatMap { it.words }.filterNot { it.marker }.map { it.ref }

/** Starts and stops recitation from a page's next hidden word. */
class RecitationControls(
    val state: RecitationState,
    val onStart: (from: WordRef) -> Unit,
    val onStop: () -> Unit,
    val onDenied: () -> Unit,
    /** What the recognizer hears, when the debugging panel is on, shown above the practice controls. */
    val debugPanel: (@Composable () -> Unit)? = null
)

/**
 * Hide-and-reveal recall practice. While it is on, the reader draws each word as a blank slot of the same width
 * until it is revealed. Words are revealed in reading order, one at a time or the rest of an ayah at once.
 *
 * Practice starts from [startAyah] when it is on the page, so a reader can practice one of the surahs a page
 * holds. Long-pressing a hidden word calls [onSelectStart] with its ayah, to start from there instead.
 *
 * With [recitation], the reciter can also reveal words by reciting them. [marks] are the words recitation
 * flagged or the reciter asked for, and [onPrompt] hears of words revealed by hand while listening.
 */
class RecallPractice(
    val revealed: Set<WordRef>,
    /** Whether a tap on the page reveals the next word. Off while a repeat range is being chosen. */
    val tapReveals: Boolean,
    val startAyah: VerseKey? = null,
    /** Ends practice and shows the page again. */
    val onExit: () -> Unit = {},
    val onSelectStart: (VerseKey) -> Unit = {},
    val marks: Map<WordRef, WordMark> = emptyMap(),
    val recitation: RecitationControls? = null,
    private val onPrompt: (List<WordRef>) -> Unit = {},
    private val onChange: (Set<WordRef>) -> Unit
) {
    private val listening get() = recitation?.state == RecitationState.Listening

    fun isHidden(word: WordRef) = word !in revealed

    /** The page's words from [startAyah] on, or all of them when practice starts on another page. */
    fun practiceOrder(order: List<WordRef>): List<WordRef> {
        val start = order.indexOfFirst { it.key == startAyah }
        return if (start > 0) order.drop(start) else order
    }

    /** The word a tap reveals next on a page with these words. */
    fun nextHidden(order: List<WordRef>): WordRef? = nextHiddenWord(practiceOrder(order), revealed)

    fun revealNext(order: List<WordRef>) {
        nextHidden(order)?.let {
            if (listening) onPrompt(listOf(it))
            onChange(revealed + it)
        }
    }

    fun revealAyah(order: List<WordRef>) {
        restOfAyah(practiceOrder(order), revealed).takeIf { it.isNotEmpty() }?.let {
            if (listening) onPrompt(it)
            onChange(revealed + it)
        }
    }

    fun reveal(words: Collection<WordRef>) {
        if (!revealed.containsAll(words)) onChange(revealed + words)
    }

    fun hideAgain(order: List<WordRef>) {
        if (order.any { it in revealed }) onChange(revealed - order.toSet())
    }
}

/** Keeps revealed words across rotation as their `surah:ayah:position` strings. */
val RevealedWordsSaver = Saver<Set<WordRef>, ArrayList<String>>(
    save = { words -> ArrayList(words.map { it.toString() }) },
    restore = { saved -> saved.mapNotNull(WordRef::parse).toSet() }
)
