package io.github.mrafik92.quran

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.platform.LocalLayoutDirection
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.semantics.traversalIndex
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.intl.LocaleList
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

/** Something a screen reader stops at on a drawn mushaf page. */
sealed interface PageReadingNode {
    val bounds: Rect

    data class Ayah(val key: VerseKey, override val bounds: Rect) : PageReadingNode
    data class Heading(val surah: Int, override val bounds: Rect) : PageReadingNode
    data class Basmala(override val bounds: Rect) : PageReadingNode
}

/**
 * Orders a drawn page for a screen reader: each ayah once, with the surah titles and basmala lines in
 * [decorations] between them, top to bottom. [bands] are the page's highlight bands in reading order.
 *
 * Compose leaves out the parts of a node that a later node covers, and drops a node that is covered entirely, so
 * the nodes must not overlap. An ayah covers the lines it has to itself. An ayah without one, which shares every
 * line it is on, covers its widest band. That band is on a shared line, so no other ayah's node covers it.
 */
fun pageReadingNodes(bands: List<SelectionArea>, decorations: List<PageReadingNode>): List<PageReadingNode> {
    val lines = bands.groupBy { it.bounds.top }
    val ayat = bands.groupBy { it.key }.map { (key, areas) ->
        val own = areas.filter { area -> lines.getValue(area.bounds.top).all { it.key == key } }.map { it.bounds }
        val bounds = own.reduceOrNull { union, next ->
            Rect(minOf(union.left, next.left), minOf(union.top, next.top), maxOf(union.right, next.right), maxOf(union.bottom, next.bottom))
        } ?: areas.maxBy { it.bounds.width }.bounds
        // Order by where the ayah starts, which follows reading order even when its node sits lower.
        areas.first().bounds.top to PageReadingNode.Ayah(key, bounds)
    }
    // Stable, so ayat starting on the same line keep their reading order.
    return (ayat + decorations.map { it.bounds.top to it }).sortedBy { it.first }.map { it.second }
}

private val StandalonePauseMark = Regex("^[\u06D6-\u06DC\u06DE\u06E9]+$")

/** Whether a space-separated piece of Tanzil's text is only a pause, hizb or sajda mark rather than a word. */
fun isStandaloneMark(word: String) = StandalonePauseMark.matches(word)

/**
 * Splits Tanzil's text of an ayah into its words, leaving out pause marks written as separate words. Returns null
 * when the count differs from the [count] Madani word positions, so a word is never read under another's label.
 */
fun ayahWordSpellings(text: String, count: Int): List<String>? =
    text.split(' ').filter { it.isNotEmpty() && !isStandaloneMark(it) }.takeIf { it.size == count }

private val Arabic by lazy { LocaleList("ar") }

/** Text marked as Arabic, so a screen reader reads it with an Arabic voice whatever the system language. */
fun arabicSpeech(text: String) = AnnotatedString(text, listOf(AnnotatedString.Range(SpanStyle(localeList = Arabic), 0, text.length)))

/**
 * Gives a page drawn on a canvas one accessibility node per ayah, surah title and basmala, in reading order.
 * The nodes have no pointer input, so taps and long presses still reach the canvas below. An ayah's click
 * opens its sheet like a tap, and its custom action lists the ayah's words to open their meanings.
 *
 * During [recall] practice an ayah reads only its shown words and how many are hidden. Its click reveals the
 * page's next word like a tap, and its custom action reveals the rest of that ayah instead of listing its words.
 */
@Composable
fun PageReadingOverlay(
    nodes: List<PageReadingNode>,
    page: MadaniPage,
    quran: Quran,
    selectedAyah: VerseKey?,
    recall: RecallPractice?,
    order: List<WordRef>,
    onAyah: (VerseKey) -> Unit,
    onWord: (MadaniWord) -> Unit,
    modifier: Modifier = Modifier
) {
    var wordsOf by remember(page) { mutableStateOf<VerseKey?>(null) }
    val openLabel = stringResource(Res.string.open_ayah_options)
    val wordsLabel = stringResource(Res.string.ayah_word_meanings)
    val revealNextLabel = stringResource(Res.string.reveal_next_word_action)
    val revealAyahLabel = stringResource(Res.string.reveal_this_ayah)
    val startHereLabel = stringResource(Res.string.recite_from_ayah)
    Layout(
        content = {
            nodes.forEachIndexed { index, node ->
                val ayahWords = if (node is PageReadingNode.Ayah) order.filter { it.key == node.key } else emptyList()
                val hidden = if (recall == null) emptyList() else ayahWords.filter { recall.isHidden(it) }
                val label = when (node) {
                    is PageReadingNode.Ayah -> {
                        val text = quran.verses.getValue(node.key.surah)[node.key.ayah - 1].text
                        if (hidden.isEmpty()) {
                            stringResource(Res.string.ayah_reading, arabicNumber(node.key.ayah), text)
                        } else {
                            recallAyahLabel(node.key, text, ayahWords, hidden)
                        }
                    }
                    is PageReadingNode.Heading -> stringResource(Res.string.surah_title, quran.surahs[node.surah - 1].arabic)
                    is PageReadingNode.Basmala -> quran.verses.getValue(1).first().text
                }
                Spacer(Modifier.semantics {
                    traversalIndex = index.toFloat()
                    text = arabicSpeech(label)
                    when (node) {
                        is PageReadingNode.Ayah -> {
                            selected = node.key == selectedAyah
                            if (recall?.tapReveals == true) {
                                onClick(revealNextLabel) { recall.revealNext(order); true }
                            } else {
                                onClick(openLabel) { onAyah(node.key); true }
                            }
                            // Listing the words would show the hidden ones, so offer to reveal them instead.
                            customActions = if (recall != null && hidden.isNotEmpty()) {
                                listOf(
                                    CustomAccessibilityAction(startHereLabel) { recall.onSelectStart(node.key); true },
                                    CustomAccessibilityAction(revealAyahLabel) { recall.reveal(hidden); true }
                                )
                            } else {
                                listOf(CustomAccessibilityAction(wordsLabel) { wordsOf = node.key; true })
                            }
                        }
                        is PageReadingNode.Heading -> heading()
                        is PageReadingNode.Basmala -> Unit
                    }
                })
            }
        },
        modifier = modifier.semantics { isTraversalGroup = true }
    ) { measurables, constraints ->
        val placeables = measurables.mapIndexed { index, measurable ->
            val bounds = nodes[index].bounds
            measurable.measure(Constraints.fixed(bounds.width.roundToInt().coerceAtLeast(0), bounds.height.roundToInt().coerceAtLeast(0)))
        }
        layout(constraints.maxWidth, constraints.maxHeight) {
            // Page coordinates are absolute, so place without mirroring for the right-to-left reader.
            placeables.forEachIndexed { index, placeable ->
                placeable.place(nodes[index].bounds.left.roundToInt(), nodes[index].bounds.top.roundToInt())
            }
        }
    }
    wordsOf?.let { key ->
        AyahWordsDialog(page, quran, key, onWord) { wordsOf = null }
    }
}

/**
 * What a screen reader says for an ayah with [hidden] words: its number, the shown words when Tanzil's spelling
 * matches the page's words one to one, and how many words are hidden.
 */
@Composable
fun recallAyahLabel(key: VerseKey, text: String, words: List<WordRef>, hidden: List<WordRef>): String {
    val shown = ayahWordSpellings(text, words.size)
        ?.filterIndexed { index, _ -> words[index] !in hidden }
        ?.joinToString(" ")
        ?.ifEmpty { null }
    return if (shown == null) {
        stringResource(Res.string.recall_ayah_hidden, arabicNumber(key.ayah), arabicNumber(hidden.size))
    } else {
        stringResource(Res.string.recall_ayah_partial, arabicNumber(key.ayah), shown, arabicNumber(hidden.size))
    }
}

/** Lists an ayah's words on the page. Choosing one opens its meaning above the list. */
@Composable
private fun AyahWordsDialog(page: MadaniPage, quran: Quran, key: VerseKey, onWord: (MadaniWord) -> Unit, onDismiss: () -> Unit) {
    val words = remember(page, key) {
        page.lines.filterIsInstance<MadaniLine.Text>().flatMap { it.words }
            .filter { it.key == key && !it.marker }.sortedBy { it.position }
    }
    val spellings = remember(words, key) { ayahWordSpellings(quran.verses.getValue(key.surah)[key.ayah - 1].text, words.size) }
    val pageFont = page.font.family
    val pageFontResolver = page.font.layoutResolver
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        DismissOnBack(onDismiss = onDismiss)
        AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text(stringResource(Res.string.ayah_words_title, arabicNumber(key.ayah))) },
            text = {
                FlowRow(Modifier.verticalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    words.forEachIndexed { index, word ->
                        val spelling = spellings?.get(index)
                        val description = spelling ?: stringResource(Res.string.word_number, arabicNumber(word.position))
                        TextButton(
                            onClick = { onWord(word) },
                            modifier = Modifier.clearAndSetSemantics {
                                text = if (spelling != null) arabicSpeech(spelling) else AnnotatedString(description)
                                role = Role.Button
                                onClick { onWord(word); true }
                            }
                        ) {
                            // Without a matching Tanzil spelling, show the word as the page draws it.
                            if (spelling != null) Text(spelling, fontFamily = QuranCalligraphy, fontSize = 24.sp)
                            else CompositionLocalProvider(LocalFontFamilyResolver provides pageFontResolver) {
                                Text(word.glyphs, fontFamily = pageFont, fontSize = 24.sp)
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.done)) } }
        )
    }
}
