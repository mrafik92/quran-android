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
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex

private val IndexArabic = FontFamily.Serif
private val indexLineHeight = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None)
private val verseOrder = compareBy(VerseKey::surah, VerseKey::ayah)
private data class IndexEntry(val key: VerseKey, val juz: Int? = null)

@Composable
internal fun QuranIndex(
    quran: Quran, tab: Int, onTab: (Int) -> Unit, listState: LazyListState,
    bookmarks: Set<String>, savedAyah: VerseKey?, revealSurah: Int,
    onRevealed: () -> Unit, onOpen: (VerseKey) -> Unit
) {
    val juzEntries = remember(quran) { quran.juzStarts.mapIndexed { index, key -> IndexEntry(key, index + 1) } }
    val surahEntries = remember(quran) {
        (juzEntries + quran.surahs.map { IndexEntry(VerseKey(it.number, 1)) })
            .sortedWith(compareBy(verseOrder) { it.key })
    }
    val savedEntries = remember(bookmarks) {
        bookmarks.map { value ->
            val (surah, ayah) = value.split(':')
            VerseKey(surah.toInt(), ayah.toInt())
        }.sortedWith(verseOrder).map { IndexEntry(it) }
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

    Column(Modifier.fillMaxSize().background(MushafPaper)) {
        IndexTabs(tab, onTab)
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
            LazyColumn(state = listState, contentPadding = PaddingValues(horizontal = 20.dp, vertical = 2.dp)) {
                if (tab == 2 && entries.isEmpty()) item {
                    Text(stringResource(R.string.bookmarks_empty), Modifier.padding(vertical = 24.dp), color = MushafGold)
                }
                items(entries, key = { (it.juz ?: 0).toString() + ":" + it.key }) { entry ->
                    val key = entry.key
                    val surah = quran.surahs[key.surah - 1]
                    val juz = entry.juz
                    val juzLabel = juz?.let { stringResource(R.string.juz_number, arabicNumber(it)) }
                    if (tab == 0 && juzLabel != null) {
                        Text(
                            juzLabel, Modifier.padding(top = 7.dp, bottom = 1.dp),
                            color = MushafGold, fontFamily = IndexArabic, fontSize = 22.sp, lineHeight = 29.sp,
                            style = MaterialTheme.typography.bodyLarge.copy(
                                platformStyle = PlatformTextStyle(includeFontPadding = false),
                                lineHeightStyle = indexLineHeight
                            )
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
                        IndexEntryRow(
                            title = juzLabel ?: surah.arabic,
                            detail = detail,
                            number = juz ?: if (tab == 2) key.ayah else key.surah,
                            current = resume != null,
                            onClick = { onOpen(destination) }
                        )
                    }
                }
            }
        }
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
private fun IndexEntryRow(title: String, detail: String, number: Int, current: Boolean, onClick: () -> Unit) {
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
            Text(arabicNumber(number), color = if (current) colors.onPrimary else colors.onSurfaceVariant, fontSize = 18.sp)
        }
        Column(Modifier.weight(1f)) {
            Text(
                title, color = MushafInk, fontFamily = IndexArabic, fontSize = 23.sp, lineHeight = 30.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodyLarge.copy(
                    platformStyle = PlatformTextStyle(includeFontPadding = false),
                    lineHeightStyle = indexLineHeight
                )
            )
            Text(detail, color = MushafGold, fontSize = 15.sp, lineHeight = 20.sp)
        }
    }
    HorizontalDivider(color = MushafGold.copy(alpha = 0.16f))
}
