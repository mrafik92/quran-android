package io.github.mrafik92.quran

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import org.jetbrains.compose.resources.stringResource

val ReaderControlSize = 48.dp

/** Room for two lines of body text, as the repeat prompt, audio errors and player title wrap, and a touch target. */
@Composable
fun playerSlotHeight(): Dp {
    val lineHeight = MaterialTheme.typography.bodyLarge.lineHeight
    return with(LocalDensity.current) { maxOf(ReaderControlSize, lineHeight.toDp() * 2) } + 8.dp
}

/**
 * The reader's single row of chrome: Back to the index at the start, then [content], which holds the place in the
 * mushaf and at most a few actions. Everything is gold on paper so the page stays the loudest thing on screen.
 */
@Composable
fun ReaderBar(onBack: () -> Unit, modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) {
    Row(
        modifier.fillMaxWidth().heightIn(min = ReaderControlSize).padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(onClick = onBack) {
            Icon(PlayerIcons.Back, contentDescription = stringResource(Res.string.index), tint = MushafGold)
        }
        content()
    }
}

/** Opens the settings sheet. It is the one place for options that are set once and left alone. */
@Composable
fun SettingsButton(tint: Color, onClick: () -> Unit) {
    IconButton(onClick = onClick) {
        Icon(PlayerIcons.Tune, contentDescription = stringResource(Res.string.settings), tint = tint)
    }
}

/**
 * Display and recitation options. [tajweed], [passages] and [recitationDebug] are null when their local assets
 * are absent, which leaves their rows out.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsSheet(
    dark: Boolean,
    onDark: (Boolean) -> Unit,
    largeText: Boolean,
    onLargeText: (Boolean) -> Unit,
    tajweed: Boolean?,
    onTajweed: (Boolean) -> Unit,
    onTajweedLegend: () -> Unit,
    passages: Boolean?,
    onPassages: (Boolean) -> Unit,
    recitationDebug: Boolean?,
    onRecitationDebug: (Boolean) -> Unit,
    reciter: Reciter,
    onReciter: (Reciter) -> Unit,
    onSources: () -> Unit,
    onDownloads: () -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    DismissSheetOnBack(sheetState, onDismiss)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
            Text(
                stringResource(Res.string.settings),
                Modifier.padding(horizontal = 24.dp).padding(bottom = 8.dp).semantics { heading() },
                style = MaterialTheme.typography.titleLarge
            )
            SwitchRow(stringResource(Res.string.dark_theme), null, dark, onDark)
            SwitchRow(stringResource(Res.string.large_text), stringResource(Res.string.large_text_hint), largeText, onLargeText)
            if (tajweed != null) {
                SwitchRow(stringResource(Res.string.tajweed_colors), null, tajweed, onTajweed)
                LinkRow(stringResource(Res.string.tajweed_legend), onTajweedLegend)
            }
            if (passages != null) {
                SwitchRow(stringResource(Res.string.passages), stringResource(Res.string.passages_hint), passages, onPassages)
            }
            if (recitationDebug != null) {
                SwitchRow(stringResource(Res.string.recite_debug), stringResource(Res.string.recite_debug_hint), recitationDebug, onRecitationDebug)
            }
            HorizontalDivider(Modifier.padding(horizontal = 24.dp, vertical = 8.dp))
            SettingsRow {
                Text(stringResource(Res.string.reciter), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                ChoiceChip(stringResource(Res.string.reciter), Reciter.entries, reciter, { stringResource(it.label) }, onPick = onReciter)
            }
            LinkRow(stringResource(Res.string.downloads), onDownloads)
            LinkRow(stringResource(Res.string.content_sources), onSources)
            val uri = LocalUriHandler.current
            LinkRow(stringResource(Res.string.privacy_policy)) { uri.openUri(PrivacyPolicyUrl) }
        }
    }
}

/** The published privacy policy, in Arabic and English. Its source is docs/privacy.md. */
private const val PrivacyPolicyUrl = "https://mrafik92.github.io/quran-android/privacy.html"

@Composable
private fun SettingsRow(modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) {
    Row(
        modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 24.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        content = content
    )
}

/** A whole-row switch: the label, an optional line on what it changes, and the switch as one touch target. */
@Composable
private fun SwitchRow(title: String, detail: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    SettingsRow(Modifier.toggleable(checked, role = Role.Switch, onValueChange = onChange)) {
        Column(Modifier.weight(1f).padding(end = 16.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (detail != null) {
                Text(detail, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
            }
        }
        Switch(checked = checked, onCheckedChange = null)
    }
}

/** A row that opens something else, in the link color so it reads apart from the switches. */
@Composable
private fun LinkRow(title: String, onClick: () -> Unit) {
    SettingsRow(Modifier.clickable(role = Role.Button, onClick = onClick)) {
        Text(title, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodyLarge)
    }
}
