package io.github.mrafik92.quran

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp

internal const val MinStudyTextScale = 0.8f
internal const val MaxStudyTextScale = 2.2f
/** One press of a zoom button, a little under a sixth larger or smaller. */
private const val StudyZoomStep = 1.15f

/**
 * Sets the text in [content] at [scale] times its size, ayat and notes alike, by scaling the font scale the text
 * sizes are read with. Spacing and touch targets keep their size.
 */
@Composable
internal fun ScaledText(scale: Float, content: @Composable () -> Unit) {
    val density = LocalDensity.current
    CompositionLocalProvider(LocalDensity provides Density(density.density, density.fontScale * scale), content = content)
}

/** Zoom-out and zoom-in buttons for the study text. Each is disabled at its limit. */
@Composable
internal fun StudyZoomButtons(options: StudyOptions, onOptions: (StudyOptions) -> Unit, tint: Color = Color.Unspecified) {
    val color = if (tint == Color.Unspecified) MaterialTheme.colorScheme.onSurfaceVariant else tint
    IconButton(
        onClick = { onOptions(options.zoomed(1 / StudyZoomStep)) },
        enabled = options.textScale > MinStudyTextScale + 0.001f
    ) {
        Icon(PlayerIcons.ZoomOut, contentDescription = stringResource(R.string.study_zoom_out), tint = color)
    }
    IconButton(
        onClick = { onOptions(options.zoomed(StudyZoomStep)) },
        enabled = options.textScale < MaxStudyTextScale - 0.001f
    ) {
        Icon(PlayerIcons.ZoomIn, contentDescription = stringResource(R.string.study_zoom_in), tint = color)
    }
}

internal enum class StudyDisplay(@StringRes val label: Int) {
    Tafseer(R.string.display_tafseer), Translation(R.string.display_translation), Both(R.string.display_both)
}

internal data class StudyOptions(
    val display: StudyDisplay,
    val tafseer: Edition,
    val translation: Edition,
    /** Whether the study view sets the tafseer under each ayah instead of the translation. */
    val tafseerBeneath: Boolean = false,
    /** The size of the ayat and notes in the study view, the ayah sheet and the note dialog, against the default. */
    val textScale: Float = 1f
) {
    /** [textScale] changed by [factor], kept within the zoom limits. */
    fun zoomed(factor: Float) = copy(textScale = (textScale * factor).coerceIn(MinStudyTextScale, MaxStudyTextScale))

    /** The edition the study view sets under each ayah. */
    val beneath get() = if (tafseerBeneath) tafseer else translation

    /** Sets [edition] under each ayah and makes it the current tafseer or translation. */
    fun beneath(edition: Edition) =
        if (edition.isTafseer) copy(tafseer = edition, tafseerBeneath = true)
        else copy(translation = edition, tafseerBeneath = false)
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun AyahSheet(
    surah: Surah,
    verse: Verse,
    page: Int,
    tajweed: Boolean,
    bookmarked: Boolean,
    options: StudyOptions,
    onOptions: (StudyOptions) -> Unit,
    onDismiss: () -> Unit,
    onBookmark: () -> Unit,
    onPlay: () -> Unit,
    onRepeat: () -> Unit,
    onStudy: () -> Unit,
    /** Starts recall practice from this ayah. Null where practice isn't offered. */
    onPractice: (() -> Unit)? = null
) {
    // Open at half height so the page stays in view; drag up for the full ayah and its tafseer. Expanded, the
    // sheet fills the screen below the status bar, so it keeps the same stops while the tafseer loads.
    val statusBar = WindowInsets.statusBars.getTop(LocalDensity.current)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState()) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
            Column(
                Modifier.fillMaxHeightBelow(statusBar).verticalScroll(rememberScrollState())
                    .padding(start = 16.dp, end = 16.dp, bottom = 24.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        stringResource(R.string.surah_ayah, surah.arabic, arabicNumber(verse.key.ayah)),
                        Modifier.weight(1f).padding(horizontal = 4.dp).semantics { heading() },
                        style = MaterialTheme.typography.titleLarge
                    )
                    StudyZoomButtons(options, onOptions)
                }
                // Actions sit above the ayah so they stay in the half-height sheet even for long ayat.
                FlowRow(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 4.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                    SheetAction(
                        PlayerIcons.Play, stringResource(R.string.action_play), stringResource(R.string.play),
                        prominent = true, onClick = onPlay
                    )
                    SheetAction(
                        PlayerIcons.Repeat, stringResource(R.string.action_repeat), stringResource(R.string.repeat_from_here),
                        onClick = onRepeat
                    )
                    SheetAction(
                        if (bookmarked) PlayerIcons.Bookmark else PlayerIcons.BookmarkOutline,
                        stringResource(if (bookmarked) R.string.action_bookmarked else R.string.action_bookmark),
                        stringResource(if (bookmarked) R.string.remove_bookmark else R.string.add_bookmark),
                        onClick = onBookmark
                    )
                    SheetAction(
                        PlayerIcons.Study, stringResource(R.string.action_study), stringResource(R.string.study_surah),
                        onClick = onStudy
                    )
                    if (onPractice != null) {
                        SheetAction(
                            PlayerIcons.Recite, stringResource(R.string.action_practice), stringResource(R.string.practice_from_here),
                            onClick = onPractice
                        )
                    }
                }
                ScaledText(options.textScale) {
                    StudyAyahCalligraphy(verse, page, tajweed, Modifier.padding(horizontal = 4.dp, vertical = 8.dp))
                }
                HorizontalDivider(Modifier.padding(vertical = 8.dp))
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    StudyDisplay.entries.forEachIndexed { index, display ->
                        SegmentedButton(
                            selected = options.display == display,
                            onClick = { onOptions(options.copy(display = display)) },
                            shape = SegmentedButtonDefaults.itemShape(index, StudyDisplay.entries.size),
                            colors = SegmentedButtonDefaults.colors(inactiveContainerColor = Color.Transparent)
                        ) {
                            Text(stringResource(display.label), maxLines = 1)
                        }
                    }
                }
                Column(Modifier.padding(horizontal = 4.dp)) {
                    // The segmented row already names a single section, so its title shows only when both do.
                    val both = options.display == StudyDisplay.Both
                    if (options.display != StudyDisplay.Translation) {
                        StudySectionHeader(
                            stringResource(R.string.tafseer).takeIf { both }, stringResource(R.string.tafseer_edition),
                            Edition.tafseers, options.tafseer
                        ) { onOptions(options.copy(tafseer = it)) }
                        StudyNoteContent(surah, verse.key, options.tafseer, options.textScale)
                    }
                    if (options.display != StudyDisplay.Tafseer) {
                        if (both) HorizontalDivider(Modifier.padding(top = 16.dp))
                        StudySectionHeader(
                            stringResource(R.string.translation).takeIf { both }, stringResource(R.string.translation_edition),
                            Edition.translations, options.translation
                        ) { onOptions(options.copy(translation = it)) }
                        StudyNoteContent(surah, verse.key, options.translation, options.textScale)
                    }
                }
            }
        }
    }
}

/** Fills the available height less [inset] pixels, which keeps an expanded sheet below the status bar. */
private fun Modifier.fillMaxHeightBelow(inset: Int) = layout { measurable, constraints ->
    val height = if (constraints.hasBoundedHeight) {
        (constraints.maxHeight - inset).coerceIn(constraints.minHeight, constraints.maxHeight)
    } else {
        constraints.minHeight
    }
    val placeable = measurable.measure(constraints.copy(minHeight = height, maxHeight = height))
    layout(placeable.width, placeable.height) { placeable.place(0, 0) }
}

/** A 48dp icon with a short caption under it. The whole column is one touch target that reads as [description]. */
@Composable
internal fun SheetAction(
    icon: ImageVector,
    caption: String,
    description: String,
    prominent: Boolean = false,
    onClick: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    Column(
        Modifier.width(56.dp).clip(MaterialTheme.shapes.medium)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            Modifier.size(48.dp).then(if (prominent) Modifier.background(colors.primary, CircleShape) else Modifier),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = description, tint = if (prominent) colors.onPrimary else colors.primary)
        }
        Text(
            caption,
            Modifier.clearAndSetSemantics {},
            style = MaterialTheme.typography.labelMedium,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/** A dropdown chip that names the selected edition, after the section [title] when there is one. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StudySectionHeader(
    title: String?,
    pickerLabel: String,
    editions: List<Edition>,
    selected: Edition,
    onPick: (Edition) -> Unit
) {
    FlowRow(
        Modifier.fillMaxWidth().padding(top = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        itemVerticalAlignment = Alignment.CenterVertically
    ) {
        if (title != null) Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
        ChoiceChip(pickerLabel, editions, selected, { stringResource(it.label) }, onPick = onPick)
    }
}

/** A dropdown chip that names the selected option and reads as "[pickerLabel]: name". */
@Composable
internal fun <T> ChoiceChip(
    pickerLabel: String,
    options: List<T>,
    selected: T,
    name: @Composable (T) -> String,
    icon: ImageVector? = null,
    label: String = name(selected),
    section: (@Composable (T) -> String)? = null,
    onPick: (T) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    val description = stringResource(R.string.current_choice, pickerLabel, name(selected))
    Box {
        AssistChip(
            onClick = { expanded = true },
            label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            modifier = Modifier.semantics { contentDescription = description },
            leadingIcon = icon?.let {
                { Icon(it, contentDescription = null, Modifier.size(AssistChipDefaults.IconSize)) }
            },
            trailingIcon = {
                Icon(PlayerIcons.ExpandMore, contentDescription = null, Modifier.size(AssistChipDefaults.IconSize))
            }
        )
        ChoiceMenu(expanded, { expanded = false }, options, selected, name, onPick, section)
    }
}

/** Lists [options] with the current one checked. A [section] title is shown above each run of options it names. */
@Composable
private fun <T> ChoiceMenu(
    expanded: Boolean,
    onDismiss: () -> Unit,
    options: List<T>,
    selected: T,
    name: @Composable (T) -> String,
    onPick: (T) -> Unit,
    section: (@Composable (T) -> String)? = null
) {
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        var previousTitle: String? = null
        options.forEach { option ->
            val title = section?.invoke(option)
            if (title != null && title != previousTitle) {
                Text(
                    title,
                    Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 4.dp).semantics { heading() },
                    color = MaterialTheme.colorScheme.primary,
                    style = MaterialTheme.typography.labelLarge
                )
            }
            previousTitle = title
            CheckedMenuItem(text = { Text(name(option)) }, selected = option == selected) {
                onPick(option)
                onDismiss()
            }
        }
    }
}

/** A menu item that marks the current choice with a leading check icon and selected semantics. */
@Composable
internal fun CheckedMenuItem(text: @Composable () -> Unit, selected: Boolean, onClick: () -> Unit) {
    DropdownMenuItem(
        text = text,
        onClick = onClick,
        modifier = Modifier.semantics { this.selected = selected },
        leadingIcon = {
            if (selected) {
                Icon(PlayerIcons.Check, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            } else {
                Box(Modifier.size(24.dp))
            }
        }
    )
}
