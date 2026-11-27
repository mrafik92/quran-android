package io.github.mrafik92.quran

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.saveable.Saver
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/** One word of an ayah, by its place among the ayah's words, counted from 1. */
internal data class WordRef(val key: VerseKey, val position: Int) {
    override fun toString() = "$key:$position"

    companion object {
        fun parse(value: String): WordRef? {
            val split = value.lastIndexOf(':')
            if (split < 0) return null
            val key = VerseKey.parse(value.substring(0, split)) ?: return null
            return WordRef(key, value.substring(split + 1).toIntOrNull() ?: return null)
        }
    }
}

internal val MadaniWord.ref get() = WordRef(key, position)

/** The page's words in reading order, leaving out the ayah numbers, which always stay visible. */
internal fun MadaniPage.recallOrder(): List<WordRef> =
    lines.filterIsInstance<MadaniLine.Text>().flatMap { it.words }.filterNot { it.marker }.map { it.ref }

/** The first word of [order] that is still hidden, which a tap reveals next. */
internal fun nextHiddenWord(order: List<WordRef>, revealed: Set<WordRef>): WordRef? = order.firstOrNull { it !in revealed }

/** The hidden words of the ayah that [nextHiddenWord] belongs to, as far as [order] has them. */
internal fun restOfAyah(order: List<WordRef>, revealed: Set<WordRef>): List<WordRef> {
    val next = nextHiddenWord(order, revealed) ?: return emptyList()
    return order.filter { it.key == next.key && it !in revealed }
}

/** Starts and stops recitation from a page's next hidden word. */
internal class RecitationControls(
    val state: RecitationState,
    val onStart: (from: WordRef) -> Unit,
    val onStop: () -> Unit,
    val onDenied: () -> Unit,
    /** What the recognizer hears, when the debugging panel is on. */
    val debug: RecitationDebugLog? = null,
    val onCloseDebug: () -> Unit = {}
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
internal class RecallPractice(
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
internal val RevealedWordsSaver = Saver<Set<WordRef>, ArrayList<String>>(
    save = { words -> ArrayList(words.map { it.toString() }) },
    restore = { saved -> saved.mapNotNull(WordRef::parse).toSet() }
)

/**
 * The page's practice controls, shown below the page while recall practice is on. Reciting and the two ways to
 * reveal sit together at the start, in the order they are reached for. Hiding the page again and ending practice
 * undo them, so they sit apart at the end as quieter icons.
 */
@Composable
internal fun RecallBar(practice: RecallPractice, order: List<WordRef>, modifier: Modifier = Modifier) {
    val anyHidden = practice.nextHidden(order) != null
    val anyRevealed = order.any { !practice.isHidden(it) }
    Column(modifier.fillMaxWidth()) {
        practice.recitation?.let { recitation ->
            recitation.debug?.let { RecitationDebugPanel(it, recitation.state != RecitationState.Idle, recitation.onCloseDebug) }
        }
        // As tall as the reader's bottom slot, which makes way for these controls while it is idle.
        Row(Modifier.fillMaxWidth().heightIn(min = playerSlotHeight()), verticalAlignment = Alignment.CenterVertically) {
            practice.recitation?.let { recitation ->
                ReciteButton(
                    recitation.state,
                    onStart = { practice.nextHidden(order)?.let(recitation.onStart) },
                    onStop = recitation.onStop,
                    onDenied = recitation.onDenied
                )
            }
            Row(Modifier.weight(1f)) {
                // While listening, the next word is a prompt for a reciter who is stuck.
                val next = if (practice.recitation?.state == RecitationState.Listening) R.string.recite_prompt else R.string.reveal_next_word
                RecallButton(stringResource(next), anyHidden, Modifier.weight(1f, fill = false)) { practice.revealNext(order) }
                RecallButton(stringResource(R.string.reveal_rest_of_ayah), anyHidden, Modifier.weight(1f, fill = false)) {
                    practice.revealAyah(order)
                }
            }
            val quiet = IconButtonDefaults.iconButtonColors(contentColor = MaterialTheme.colorScheme.onSurfaceVariant)
            IconButton(onClick = { practice.hideAgain(order) }, enabled = anyRevealed, colors = quiet) {
                Icon(PlayerIcons.HideWording, stringResource(R.string.hide_page_again))
            }
            IconButton(onClick = practice.onExit, colors = quiet) {
                Icon(PlayerIcons.Close, stringResource(R.string.end_practice))
            }
        }
    }
}

@Composable
private fun RecallButton(label: String, enabled: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    // Narrower sides than the default, so the labels fit whole at larger text sizes.
    TextButton(onClick = onClick, enabled = enabled, modifier = modifier, contentPadding = PaddingValues(horizontal = 8.dp)) {
        Text(label, color = if (enabled) MushafGold else MushafGold.copy(alpha = 0.38f), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
