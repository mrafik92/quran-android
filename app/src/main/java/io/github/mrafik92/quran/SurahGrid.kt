package io.github.mrafik92.quran

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

/** The surahs that start in the juz of [juz], which covers more than one juz where the first have no surah start. */
internal data class JuzGroup(val juz: IntRange, val surahs: List<Int>)

/**
 * Surahs grouped by the juz they start in, from [startJuz] (the juz of each surah, by surah number from 1). A juz
 * in which no surah starts, such as juz 2 inside Al-Baqara, joins the label of the next group, so no group is empty.
 */
internal fun surahJuzGroups(startJuz: List<Int>, juzCount: Int): List<JuzGroup> {
    val groups = mutableListOf<JuzGroup>()
    var from = 1
    for (juz in 1..juzCount) {
        val surahs = startJuz.indices.filter { startJuz[it] == juz }.map { it + 1 }
        if (surahs.isEmpty()) continue
        groups += JuzGroup(from..juz, surahs)
        from = juz + 1
    }
    // A last juz with no surah start of its own still belongs to the last group.
    if (from <= juzCount && groups.isNotEmpty()) groups[groups.lastIndex] = groups.last().let { it.copy(juz = it.juz.first..juzCount) }
    return groups
}

/**
 * Every surah as a small tile, grouped by the juz it starts in. Each group has its juz once, in a narrow column at
 * the reading side, beside rows of about three tiles on a phone. [savedAyah] marks the surah to resume, whose tile
 * opens at the saved ayah instead of the first, and [currentSurah] the surah on screen.
 */
@Composable
internal fun SurahGrid(
    quran: Quran,
    state: LazyListState,
    savedAyah: VerseKey?,
    currentSurah: Int?,
    onOpen: (VerseKey) -> Unit,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(horizontal = 16.dp, vertical = 8.dp)
) {
    val startJuz = remember(quran) { surahStartJuz(quran.surahs.size, quran.juzStarts) }
    val groups = remember(startJuz) { surahJuzGroups(startJuz, quran.juzStarts.size) }
    BoxWithConstraints(modifier) {
        val tilesWidth = maxWidth - contentPadding.calculateStartPadding(LayoutDirection.Ltr) -
            contentPadding.calculateEndPadding(LayoutDirection.Ltr) - JuzColumnWidth
        val columns = (tilesWidth / SurahTileMinWidth).toInt().coerceAtLeast(2)
        LazyColumn(state = state, contentPadding = contentPadding) {
            itemsIndexed(groups, key = { _, group -> group.juz.first }) { index, group ->
                if (index > 0) HorizontalDivider(Modifier.padding(vertical = 6.dp), color = MaterialTheme.colorScheme.outlineVariant)
                Row {
                    JuzLabel(group.juz, Modifier.width(JuzColumnWidth))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        group.surahs.chunked(columns).forEach { row ->
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                row.forEach { number ->
                                    val surah = quran.surahs[number - 1]
                                    val resume = savedAyah?.takeIf { it.surah == number }
                                    SurahTile(
                                        quran, surah, startJuz[number - 1], resume, current = number == currentSurah,
                                        Modifier.weight(1f)
                                    ) { onOpen(resume ?: VerseKey(number, 1)) }
                                }
                                // Keep a short last row's tiles the width of the others.
                                repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                            }
                        }
                    }
                }
            }
        }
    }
}

private val JuzColumnWidth = 52.dp
private val SurahTileMinWidth = 100.dp

/** Index of the group that holds [surah] in [SurahGrid]'s list. */
internal fun surahGridIndex(quran: Quran, surah: Int): Int {
    val startJuz = surahStartJuz(quran.surahs.size, quran.juzStarts)
    return surahJuzGroups(startJuz, quran.juzStarts.size).indexOfFirst { surah in it.surahs }.coerceAtLeast(0)
}

/** "الجزء" over the juz number, or numbers such as ٢–٣ for juz that share a group. */
@Composable
private fun JuzLabel(juz: IntRange, modifier: Modifier = Modifier) {
    val spoken = juz.map { stringResource(R.string.juz_number, arabicNumber(it)) }.joinToString(ArabicSeparator)
    Column(
        modifier.heightIn(min = 48.dp).padding(end = 6.dp).semantics { heading(); contentDescription = spoken },
        verticalArrangement = Arrangement.Center
    ) {
        Text(stringResource(R.string.juz_tab_single), color = MushafGold, fontSize = 11.sp, lineHeight = 14.sp)
        Text(ayahRangeLabel(juz.first, juz.last), color = MushafGold, fontSize = 17.sp, lineHeight = 22.sp, maxLines = 1)
    }
}

@Composable
private fun SurahTile(
    quran: Quran,
    surah: Surah,
    juz: Int,
    resume: VerseKey?,
    current: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val destination = resume ?: VerseKey(surah.number, 1)
    // The tile shows the number and name. The rest of the list's detail is read to a screen reader.
    val description = arabicList(
        surah.arabic,
        stringResource(R.string.surah_number, arabicNumber(surah.number)),
        when (surah.revelation) {
            "Meccan" -> stringResource(R.string.meccan)
            "Medinan" -> stringResource(R.string.medinan)
            else -> null
        },
        stringResource(R.string.ayah_count, arabicNumber(surah.count)),
        stringResource(R.string.juz_number, arabicNumber(juz)),
        stringResource(R.string.page_number, arabicNumber(quran.pageIndex(destination) + 1)),
        resume?.let { stringResource(R.string.continue_reading) }
    )
    val fill = when {
        resume != null -> colors.primaryContainer
        current -> colors.secondaryContainer
        else -> colors.surfaceContainerLow
    }
    val ink = if (resume != null) colors.onPrimaryContainer else MushafInk
    Row(
        modifier.heightIn(min = 48.dp).clip(MaterialTheme.shapes.medium).background(fill)
            .clickable(role = Role.Button, onClick = onClick)
            .clearAndSetSemantics {
                contentDescription = description
                role = Role.Button
            }
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(
            arabicNumber(surah.number), color = if (resume != null) colors.onPrimaryContainer else MushafGold,
            fontSize = 12.sp, maxLines = 1
        )
        Text(surah.arabic, color = ink, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/**
 * Hosts [content] with the surah grid as a panel over it. The panel slides in from the reading side (the right,
 * in Arabic) when [open], and while [edgeEnabled] it can be pulled in by dragging inward from that screen edge.
 * Android reserves the screen edges for its Back gesture, so the app asks for a short middle stretch of the edge,
 * the most the system grants. Dragging the panel back, tapping outside it, its close button or Back closes it.
 */
@Composable
internal fun SurahPanelHost(
    quran: Quran?,
    open: Boolean,
    onOpenChange: (Boolean) -> Unit,
    edgeEnabled: Boolean,
    savedAyah: VerseKey?,
    currentSurah: Int?,
    onOpen: (VerseKey) -> Unit,
    content: @Composable () -> Unit
) {
    val scope = rememberCoroutineScope()
    val progress = remember { Animatable(0f) }
    val setOpen by rememberUpdatedState(onOpenChange)
    LaunchedEffect(open) { progress.animateTo(if (open) 1f else 0f, tween(220)) }
    BackHandler(open) { setOpen(false) }
    val gridState = rememberLazyListState()
    LaunchedEffect(open, currentSurah) {
        if (open && quran != null && currentSurah != null) {
            gridState.scrollToItem(surahGridIndex(quran, currentSurah))
        }
    }
    // Start is the reading side in the app's direction, so the panel and its pull edge follow the language.
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val width = minOf(maxWidth * 0.86f, 380.dp)
        val density = LocalDensity.current
        val widthPx = with(density) { width.toPx() }
        val edgePx = with(density) { PanelEdge.toPx() }
        // Positive when a horizontal movement points into the screen from the reading side.
        fun inward(dx: Float) = if (rtl) -dx else dx
        fun drag(dx: Float) {
            scope.launch { progress.snapTo((progress.value + inward(dx) / widthPx).coerceIn(0f, 1f)) }
        }
        fun settle(velocityX: Float) {
            val target = when {
                inward(velocityX) > 600f -> true
                inward(velocityX) < -600f -> false
                else -> progress.value > 0.5f
            }
            scope.launch { progress.animateTo(if (target) 1f else 0f, tween(180)) }
            setOpen(target)
        }
        val dragState = rememberDraggableState(::drag)
        // Watches touches before the reader sees them. A touch that starts at the reading-side edge and moves
        // inward pulls the panel. Anything else, including a tap at the edge, goes on to the page.
        val edgePull = if (quran == null || !edgeEnabled || open) Modifier else Modifier.pointerInput(rtl, widthPx) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                val fromEdge = if (rtl) down.position.x > size.width - edgePx else down.position.x < edgePx
                if (!fromEdge) return@awaitEachGesture
                val velocity = VelocityTracker()
                var pulling = false
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                    velocity.addPosition(change.uptimeMillis, change.position)
                    val offset = change.position - down.position
                    if (!pulling && inward(offset.x) > viewConfiguration.touchSlop && abs(offset.x) > abs(offset.y)) {
                        pulling = true
                    }
                    if (pulling) {
                        drag(change.positionChange().x)
                        change.consume()
                    }
                    if (!change.pressed) break
                }
                if (pulling) settle(velocity.calculateVelocity().x)
            }
        }
        Box(Modifier.fillMaxSize().then(edgePull)) {
            content()
            if (edgeEnabled) {
                // Asks the system to leave this stretch of the edge to the app. It has no touch handling of its own.
                Box(Modifier.align(Alignment.CenterStart).width(PanelEdge).fillMaxHeight(0.3f).systemGestureExclusion())
            }
        }
        if (quran != null && progress.value > 0f) {
            Box(
                Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.32f * progress.value))
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                        setOpen(false)
                    }
            )
            Surface(
                Modifier.align(Alignment.CenterStart).width(width).fillMaxHeight()
                    .offset { IntOffset((-(1f - progress.value) * widthPx).roundToInt(), 0) }
                    .draggable(dragState, Orientation.Horizontal, onDragStopped = { settle(it) }),
                color = MushafPaper,
                shadowElevation = 6.dp
            ) {
                val title = stringResource(R.string.surahs)
                Column(Modifier.windowInsetsPadding(WindowInsets.safeDrawing).semantics { paneTitle = title }) {
                    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            title, Modifier.weight(1f).semantics { heading() },
                            color = MushafInk, style = MaterialTheme.typography.titleLarge
                        )
                        IconButton(onClick = { setOpen(false) }) {
                            Icon(PlayerIcons.Close, contentDescription = stringResource(R.string.close_surah_list), tint = MushafGold)
                        }
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    SurahGrid(
                        quran, gridState, savedAyah, currentSurah,
                        onOpen = { key ->
                            setOpen(false)
                            onOpen(key)
                        },
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                    )
                }
            }
        }
    }
}

/** Width of the reading-side edge a drag can pull the surah panel from. */
private val PanelEdge = 24.dp
