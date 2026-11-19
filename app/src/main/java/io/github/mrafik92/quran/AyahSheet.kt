package io.github.mrafik92.quran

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
import androidx.compose.ui.unit.dp

internal enum class StudyDisplay(val label: String) {
    Tafseer("Tafseer"), Translation("Translation"), Both("Both")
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
            Text("${surah.name} · Ayah ${verse.key.ayah}", style = MaterialTheme.typography.titleLarge)
            StudyAyahCalligraphy(verse, page, tajweed, Modifier.padding(vertical = 8.dp))
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                AyahAction(PlayerIcons.Play, "Play", prominent = true, onClick = onPlay)
                AyahAction(PlayerIcons.Repeat, "Repeat from here", onClick = onRepeat)
                Picker("Reciter", Reciter.entries, reciter, { it.label }, PlayerIcons.Headphones, onReciter)
                AyahAction(
                    if (bookmarked) PlayerIcons.Bookmark else PlayerIcons.BookmarkOutline,
                    if (bookmarked) "Remove bookmark" else "Bookmark",
                    onClick = onBookmark
                )
                AyahAction(PlayerIcons.Study, "Full surah study", onClick = onStudy)
            }
            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            FlowRow {
                Picker("Show: " + options.display.label, StudyDisplay.entries, options.display, { it.label }) {
                    onOptions(options.copy(display = it))
                }
                if (options.display != StudyDisplay.Translation) {
                    Picker("Tafseer edition", Edition.tafseers, options.tafseer, { it.label }) {
                        onOptions(options.copy(tafseer = it))
                    }
                }
                if (options.display != StudyDisplay.Tafseer) {
                    Picker("Translation edition", Edition.translations, options.translation, { it.label }) {
                        onOptions(options.copy(translation = it))
                    }
                }
            }
            if (options.display != StudyDisplay.Translation) {
                Text("Tafseer", style = MaterialTheme.typography.titleMedium)
                StudyNoteContent(surah, verse.key, options.tafseer)
            }
            if (options.display != StudyDisplay.Tafseer) {
                if (options.display == StudyDisplay.Both) HorizontalDivider(Modifier.padding(vertical = 12.dp))
                Text("Translation", style = MaterialTheme.typography.titleMedium)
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
