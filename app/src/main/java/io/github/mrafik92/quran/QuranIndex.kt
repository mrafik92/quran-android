package io.github.mrafik92.quran

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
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

/** A bookmarked ayah, or the juz that start at [key]. */
internal data class IndexEntry(val key: VerseKey, val juz: IntRange? = null)

/** The juz each surah starts in, by surah number from 1, for juz that start at [juzStarts]. */
internal fun surahStartJuz(surahCount: Int, juzStarts: List<VerseKey>): List<Int> =
    (1..surahCount).map { surah -> juzStarts.indexOfLast { verseOrder.compare(it, VerseKey(surah, 1)) <= 0 } + 1 }

@Composable
internal fun QuranIndex(
    quran: Quran, tab: Int, onTab: (Int) -> Unit, surahGrid: LazyGridState, listState: LazyListState,
    bookmarks: Set<String>, savedAyah: VerseKey?, revealSurah: Int,
    onRevealed: () -> Unit, onOpen: (VerseKey) -> Unit, onToggleBookmark: (VerseKey) -> Unit
) {
    val juzEntries = remember(quran) { quran.juzStarts.mapIndexed { index, key -> IndexEntry(key, index + 1..index + 1) } }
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
    LaunchedEffect(tab, revealSurah, surahGrid) {
        if (tab == 0 && revealSurah != 0) {
            // Keep the row above in view too, so the revealed surah isn't pressed against the tabs.
            surahGrid.scrollToItem((surahGridIndex(revealSurah) - 3).coerceAtLeast(0))
            onRevealed()
        }
    }
    val entries = if (tab == 1) juzEntries else savedEntries

    // The undo prompt for a removed bookmark floats over the bottom of the list.
    Box(Modifier.fillMaxSize()) { Column(Modifier.fillMaxSize().background(MushafPaper)) {
        IndexTabs(tab, onTab)
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
            if (tab == 0) {
                SurahGrid(quran, surahGrid, savedAyah, currentSurah = null, onOpen = onOpen)
            } else LazyColumn(state = listState, contentPadding = PaddingValues(horizontal = 20.dp, vertical = 2.dp)) {
                if (tab == 2 && entries.isEmpty()) item { BookmarksEmpty() }
                items(entries, key = { (it.juz?.first ?: 0).toString() + ":" + it.key }) { entry ->
                    val key = entry.key
                    val surah = quran.surahs[key.surah - 1]
                    val juz = entry.juz
                    val juzLabel = juz?.map { stringResource(R.string.juz_number, arabicNumber(it)) }?.joinToString(ArabicSeparator)
                    val page = arabicNumber(quran.pageIndex(key) + 1)
                    val pageLabel = stringResource(R.string.page_number, page)
                    val ayahLabel = stringResource(R.string.ayah_number, arabicNumber(key.ayah))
                    // The page number has its own column, so the line under the name stays to a few words.
                    val detail = if (tab == 1) arabicList(surah.arabic, ayahLabel) else arabicList(ayahLabel, pageLabel)
                    val ayahTitle = stringResource(R.string.surah_ayah, surah.arabic, arabicNumber(key.ayah))
                    IndexEntryRow(
                        title = juzLabel ?: surah.arabic,
                        detail = detail,
                        number = juz?.first,
                        page = if (tab == 2) null else page to pageLabel,
                        onClick = { onOpen(key) },
                        // A bookmark shows the start of its ayah in place of a repeated ayah number.
                        preview = if (tab == 2) quran.verses.getValue(key.surah)[key.ayah - 1].text else null,
                        onRemove = if (tab == 2) ({ removeBookmark(key, ayahTitle) }) else null,
                        removeLabel = stringResource(R.string.remove_bookmark_of, ayahTitle)
                    )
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

/**
 * One juz or bookmark line: a number or bookmark mark, the name over a short [detail], and the [page] it opens
 * (shown and spoken forms) at the far edge. Rows are set apart by space alone.
 */
@Composable
private fun IndexEntryRow(
    title: String, detail: String, number: Int?, page: Pair<String, String>?, onClick: () -> Unit,
    preview: String? = null, onRemove: (() -> Unit)? = null, removeLabel: String = ""
) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 64.dp).padding(horizontal = 4.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            Modifier.size(36.dp),
            contentAlignment = Alignment.Center
        ) {
            if (number != null) {
                Text(arabicNumber(number), color = MushafGold, fontSize = 16.sp)
            } else {
                Icon(PlayerIcons.Bookmark, contentDescription = null, Modifier.size(20.dp), tint = colors.primary)
            }
        }
        Column(Modifier.weight(1f)) {
            Text(
                title, color = MushafInk, fontSize = 21.sp, lineHeight = 28.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodyLarge.copy(
                    platformStyle = PlatformTextStyle(includeFontPadding = false),
                    lineHeightStyle = indexLineHeight
                )
            )
            Text(
                detail, color = colors.onSurfaceVariant,
                fontSize = 14.sp, lineHeight = 20.sp
            )
            if (preview != null) {
                Text(
                    preview, color = MushafInk, fontFamily = QuranCalligraphy, fontSize = 19.sp,
                    lineHeight = 19.sp * QuranLineHeight, maxLines = 1, overflow = TextOverflow.Ellipsis
                )
            }
        }
        if (page != null) {
            Text(
                page.first, Modifier.padding(end = 8.dp).semantics { contentDescription = page.second },
                color = MushafGold, fontSize = 15.sp, maxLines = 1
            )
        }
        if (onRemove != null) {
            IconButton(onClick = onRemove) {
                Icon(PlayerIcons.Close, contentDescription = removeLabel, tint = MushafGold)
            }
        }
    }
}
