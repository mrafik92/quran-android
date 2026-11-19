package io.github.mrafik92.quran

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import kotlinx.coroutines.launch

private val indexLineHeight = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None)
private val verseOrder = compareBy(VerseKey::surah, VerseKey::ayah)

/** A surah or bookmarked ayah, or the juz that start at [key]. */
internal data class IndexEntry(val key: VerseKey, val juz: IntRange? = null)

/**
 * Surahs in order, each juz heading placed where that juz starts. Juz that start one after another with no surah
 * between them, such as 2 and 3 inside Al-Baqara, share one heading so neither reads as an empty section.
 */
internal fun surahIndexEntries(surahCount: Int, juzStarts: List<VerseKey>): List<IndexEntry> {
    val headings = juzStarts.mapIndexed { index, key -> IndexEntry(key, index + 1..index + 1) }
    val surahs = (1..surahCount).map { IndexEntry(VerseKey(it, 1)) }
    // The sort is stable, so a juz that starts with a surah keeps its heading above that surah.
    val entries = mutableListOf<IndexEntry>()
    (headings + surahs).sortedWith(compareBy(verseOrder) { it.key }).forEach { entry ->
        val previous = entries.lastOrNull()?.juz
        if (previous != null && entry.juz != null) {
            entries[entries.lastIndex] = entries.last().copy(juz = previous.first..entry.juz.last)
        } else {
            entries += entry
        }
    }
    return entries
}

@Composable
internal fun QuranIndex(
    quran: Quran, tab: Int, onTab: (Int) -> Unit, listState: LazyListState,
    bookmarks: Set<String>, savedAyah: VerseKey?, revealSurah: Int,
    onRevealed: () -> Unit, onOpen: (VerseKey) -> Unit, onToggleBookmark: (VerseKey) -> Unit
) {
    val juzEntries = remember(quran) { quran.juzStarts.mapIndexed { index, key -> IndexEntry(key, index + 1..index + 1) } }
    val surahEntries = remember(quran) { surahIndexEntries(quran.surahs.size, quran.juzStarts) }
    val savedEntries = remember(bookmarks) {
        bookmarks.map { value ->
            val (surah, ayah) = value.split(':')
            VerseKey(surah.toInt(), ayah.toInt())
        }.sortedWith(verseOrder).map { IndexEntry(it) }
    }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val undo = stringResource(R.string.undo)
    val removedMessage = stringResource(R.string.bookmark_removed)
    fun removeBookmark(key: VerseKey, label: String) {
        onToggleBookmark(key)
        snackbar.currentSnackbarData?.dismiss()
        scope.launch {
            val result = snackbar.showSnackbar(removedMessage.format(label), undo, duration = SnackbarDuration.Long)
            if (result == SnackbarResult.ActionPerformed) onToggleBookmark(key)
        }
    }
    LaunchedEffect(tab, revealSurah, listState) {
        if (tab == 0 && revealSurah != 0) {
            val index = surahEntries.indexOfFirst { it.juz == null && it.key.surah == revealSurah }
            if (index >= 0) listState.scrollToItem((index - 1).coerceAtLeast(0))
            onRevealed()
        }
    }
    val entries = when (tab) {
        0 -> surahEntries
        1 -> juzEntries
        else -> savedEntries
    }

    // The undo prompt for a removed bookmark floats over the bottom of the list.
    Box(Modifier.fillMaxSize()) { Column(Modifier.fillMaxSize().background(MushafPaper)) {
        IndexTabs(tab, onTab)
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
            LazyColumn(state = listState, contentPadding = PaddingValues(horizontal = 20.dp, vertical = 2.dp)) {
                if (tab == 2 && entries.isEmpty()) item { BookmarksEmpty() }
                items(entries, key = { (it.juz?.first ?: 0).toString() + ":" + it.key }) { entry ->
                    val key = entry.key
                    val surah = quran.surahs[key.surah - 1]
                    val juz = entry.juz
                    val juzLabel = juz?.map { stringResource(R.string.juz_number, arabicNumber(it)) }?.joinToString(" · ")
                    if (tab == 0 && juzLabel != null) {
                        // A small section label, clearly below the surah names it groups.
                        Text(
                            juzLabel,
                            Modifier.fillMaxWidth().padding(start = 4.dp, top = 14.dp, bottom = 4.dp).semantics { heading() },
                            color = MushafGold,
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                        )
                    } else {
                        val resume = savedAyah?.takeIf { tab == 0 && it.surah == key.surah }
                        val destination = resume ?: key
                        val page = arabicNumber(quran.pageIndex(destination) + 1)
                        val pageLabel = stringResource(if (resume != null) R.string.last_page else R.string.page_number, page)
                        val ayahLabel = stringResource(R.string.ayah_number, arabicNumber(key.ayah))
                        val detail = when (tab) {
                            0 -> listOfNotNull(
                                pageLabel, stringResource(R.string.ayah_count, arabicNumber(surah.count)),
                                when (surah.revelation) {
                                    "Meccan" -> stringResource(R.string.meccan)
                                    "Medinan" -> stringResource(R.string.medinan)
                                    else -> null
                                }
                            ).joinToString(" · ")
                            1 -> listOf(surah.arabic, ayahLabel, pageLabel).joinToString(" · ")
                            else -> "$ayahLabel · $pageLabel"
                        }
                        val ayahTitle = stringResource(R.string.surah_ayah, surah.arabic, arabicNumber(key.ayah))
                        IndexEntryRow(
                            title = juzLabel ?: surah.arabic,
                            detail = detail,
                            number = juz?.first ?: if (tab == 2) null else key.surah,
                            current = resume != null,
                            onClick = { onOpen(destination) },
                            // A bookmark shows the start of its ayah in place of a repeated ayah number.
                            preview = if (tab == 2) quran.verses.getValue(key.surah)[key.ayah - 1].text else null,
                            onRemove = if (tab == 2) ({ removeBookmark(key, ayahTitle) }) else null,
                            removeLabel = stringResource(R.string.remove_bookmark_of, ayahTitle)
                        )
                    }
                }
            }
        }
    }
    SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter))
    }
}

@Composable
private fun BookmarksEmpty() {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Icon(PlayerIcons.BookmarkOutline, contentDescription = null, Modifier.size(40.dp), tint = MushafGold)
        Text(
            stringResource(R.string.bookmarks_empty), color = MushafInk, textAlign = TextAlign.Center,
            style = MaterialTheme.typography.titleMedium
        )
        Text(
            stringResource(R.string.bookmarks_empty_hint), color = MushafGold, textAlign = TextAlign.Center,
            style = MaterialTheme.typography.bodyLarge
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun IndexTabs(tab: Int, onTab: (Int) -> Unit) {
    val labels = listOf(R.string.surahs, R.string.juz_tab, R.string.bookmarks)
    val colors = SegmentedButtonDefaults.colors()
    BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
        // Preserve the full labels if the row becomes wider than the viewport.
        SingleChoiceSegmentedButtonRow(Modifier.horizontalScroll(rememberScrollState()).widthIn(min = maxWidth)) {
            labels.forEachIndexed { index, label ->
                val selected = tab == index
                Surface(
                    selected = selected,
                    onClick = { onTab(index) },
                    modifier = Modifier.weight(1f).defaultMinSize(minHeight = 40.dp)
                        .zIndex(if (selected) 1f else 0f)
                        .semantics { role = Role.Tab },
                    shape = SegmentedButtonDefaults.itemShape(index, labels.size),
                    color = if (selected) colors.activeContainerColor else colors.inactiveContainerColor,
                    contentColor = if (selected) colors.activeContentColor else colors.inactiveContentColor,
                    border = BorderStroke(1.dp, if (selected) colors.activeBorderColor else colors.inactiveBorderColor)
                ) {
                    Box(Modifier.padding(horizontal = 8.dp, vertical = 4.dp), contentAlignment = Alignment.Center) {
                        Text(
                            stringResource(label), fontSize = 15.sp, maxLines = 1, softWrap = false,
                            style = MaterialTheme.typography.labelLarge
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun IndexEntryRow(
    title: String, detail: String, number: Int?, current: Boolean, onClick: () -> Unit,
    preview: String? = null, onRemove: (() -> Unit)? = null, removeLabel: String = ""
) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 68.dp).padding(horizontal = 4.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            Modifier.size(42.dp).background(if (current) colors.primary else colors.surfaceVariant, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            if (number != null) {
                Text(arabicNumber(number), color = if (current) colors.onPrimary else colors.onSurfaceVariant, fontSize = 18.sp)
            } else {
                Icon(PlayerIcons.Bookmark, contentDescription = null, Modifier.size(20.dp), tint = colors.primary)
            }
        }
        Column(Modifier.weight(1f)) {
            Text(
                title, color = MushafInk, fontSize = 23.sp, lineHeight = 30.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodyLarge.copy(
                    platformStyle = PlatformTextStyle(includeFontPadding = false),
                    lineHeightStyle = indexLineHeight
                )
            )
            Text(detail, color = MushafGold, fontSize = 15.sp, lineHeight = 20.sp)
            if (preview != null) {
                Text(
                    preview, color = MushafInk, fontFamily = QuranCalligraphy, fontSize = 19.sp,
                    lineHeight = 19.sp * QuranLineHeight, maxLines = 1, overflow = TextOverflow.Ellipsis
                )
            }
        }
        if (onRemove != null) {
            IconButton(onClick = onRemove) {
                Icon(PlayerIcons.Close, contentDescription = removeLabel, tint = MushafGold)
            }
        }
    }
    HorizontalDivider(color = MushafGold.copy(alpha = 0.16f))
}
