package io.github.mrafik92.quran

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun AyahSheet(
    surah: Surah,
    verse: Verse,
    reciter: Reciter,
    bookmarked: Boolean,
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
            Text(
                verse.text,
                Modifier.fillMaxWidth().padding(vertical = 4.dp),
                textAlign = TextAlign.Right,
                fontFamily = FontFamily(Font(R.font.amiri_quran)),
                fontSize = 26.sp,
                lineHeight = 42.sp
            )
            FlowRow {
                TextButton(onClick = onPlay) { Text("Play") }
                TextButton(onClick = onRepeat) { Text("Repeat from here") }
                Picker("Reciter", Reciter.entries, reciter, { it.label }, onReciter)
                TextButton(onClick = onBookmark) { Text(if (bookmarked) "Remove bookmark" else "Bookmark") }
                TextButton(onClick = onStudy) { Text("Translations") }
            }
            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            Text("Tafseer", style = MaterialTheme.typography.titleMedium)
            TafseerContent(surah, verse.key)
        }
    }
}
