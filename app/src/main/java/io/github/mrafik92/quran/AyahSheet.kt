package io.github.mrafik92.quran

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Text
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp

internal enum class StudyDisplay(@StringRes val label: Int) {
    Tafseer(R.string.tafseer), Translation(R.string.translation), Both(R.string.study_both)
}

internal data class StudyOptions(
    val display: StudyDisplay,
    val tafseer: Edition,
    val translation: Edition
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun AyahSheet(
    surah: Surah,
    verse: Verse,
    page: Int,
    tajweed: Boolean,
    reciter: Reciter,
    bookmarked: Boolean,
    options: StudyOptions,
    onOptions: (StudyOptions) -> Unit,
    onDismiss: () -> Unit,
    onReciter: (Reciter) -> Unit,
    onBookmark: () -> Unit,
    onPlay: () -> Unit,
    onRepeat: () -> Unit,
    onStudy: () -> Unit
) {
    // Open fully, at 90% of the screen, so the ayah, controls and tafseer have room without dragging.
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            Modifier.fillMaxHeight(0.9f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp)
        ) {
            Text(stringResource(R.string.surah_ayah, surah.arabic, arabicNumber(verse.key.ayah)), style = MaterialTheme.typography.titleLarge)
            StudyAyahCalligraphy(verse, page, tajweed, Modifier.padding(vertical = 8.dp))
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                AyahAction(PlayerIcons.Play, stringResource(R.string.play), prominent = true, onClick = onPlay)
                AyahAction(PlayerIcons.Repeat, stringResource(R.string.repeat_from_here), onClick = onRepeat)
                Picker(stringResource(R.string.reciter), Reciter.entries, reciter, { stringResource(it.label) }, PlayerIcons.Headphones, onReciter)
                AyahAction(
                    if (bookmarked) PlayerIcons.Bookmark else PlayerIcons.BookmarkOutline,
                    if (bookmarked) stringResource(R.string.remove_bookmark) else stringResource(R.string.add_bookmark),
                    onClick = onBookmark
                )
                AyahAction(PlayerIcons.Study, stringResource(R.string.study_surah), onClick = onStudy)
            }
            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            FlowRow {
                Picker(stringResource(R.string.study_display, stringResource(options.display.label)), StudyDisplay.entries, options.display, { stringResource(it.label) }) {
                    onOptions(options.copy(display = it))
                }
                if (options.display != StudyDisplay.Translation) {
                    Picker(stringResource(R.string.tafseer_edition), Edition.tafseers, options.tafseer, { stringResource(it.label) }) {
                        onOptions(options.copy(tafseer = it))
                    }
                }
                if (options.display != StudyDisplay.Tafseer) {
                    Picker(stringResource(R.string.translation_edition), Edition.translations, options.translation, { stringResource(it.label) }) {
                        onOptions(options.copy(translation = it))
                    }
                }
            }
            if (options.display != StudyDisplay.Translation) {
                Text(stringResource(R.string.tafseer), style = MaterialTheme.typography.titleMedium)
                StudyNoteContent(surah, verse.key, options.tafseer)
            }
            if (options.display != StudyDisplay.Tafseer) {
                if (options.display == StudyDisplay.Both) HorizontalDivider(Modifier.padding(vertical = 12.dp))
                Text(stringResource(R.string.translation), style = MaterialTheme.typography.titleMedium)
                StudyNoteContent(surah, verse.key, options.translation)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AyahAction(icon: ImageVector, label: String, prominent: Boolean = false, onClick: () -> Unit) {
    TooltipBox(
        positionProvider = TooltipDefaults.rememberPlainTooltipPositionProvider(),
        tooltip = { PlainTooltip { Text(label) } },
        state = rememberTooltipState()
    ) {
        if (prominent) {
            FilledIconButton(onClick = onClick) { Icon(icon, contentDescription = label) }
        } else {
            IconButton(onClick = onClick) {
                Icon(icon, contentDescription = label, tint = MaterialTheme.colorScheme.primary)
            }
        }
    }
}
