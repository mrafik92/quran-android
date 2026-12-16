package io.github.mrafik92.quran

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.jetbrains.compose.resources.stringResource

/**
 * The mushaf reader's bottom slot. It keeps one height whether it is idle, shows the player, or asks for the
 * end of a repeat range, so the page above never reflows. Choosing a repeat range takes the slot from the
 * player until the range is chosen or cancelled. An idle slot can carry a one-time [hint], which keeps hints
 * off the page itself.
 */
@Composable
internal fun ReaderFooter(
    repeatMessage: String?,
    onCancelRepeat: () -> Unit,
    playerControls: (@Composable RowScope.() -> Unit)?,
    hint: String?,
    onHintDismissed: () -> Unit,
    practicing: Boolean
) {
    // During recall practice an idle slot gives its room to the practice controls, which are the same height,
    // so starting and ending practice never resizes the page.
    val yielded = practicing && repeatMessage == null && playerControls == null
    Box(
        Modifier.fillMaxWidth().background(MushafPaper)
            .windowInsetsPadding(BottomAppBarDefaults.windowInsets)
            .height(if (yielded) 0.dp else playerSlotHeight())
    ) {
        when {
            repeatMessage != null -> RepeatPrompt(repeatMessage, onCancelRepeat, Modifier.fillMaxSize())
            playerControls != null -> BottomAppBar(
                modifier = Modifier.fillMaxSize(),
                windowInsets = WindowInsets(0, 0, 0, 0),
                contentPadding = PaddingValues(0.dp),
                content = playerControls
            )
            hint != null && !yielded -> Row(
                Modifier.fillMaxSize().padding(start = 16.dp).semantics { liveRegion = LiveRegionMode.Polite },
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    hint, Modifier.weight(1f),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium
                )
                TextButton(onClick = onHintDismissed) { Text(stringResource(Res.string.hint_got_it)) }
            }
        }
    }
}

/**
 * The ayah being recited, over the reciter's name and, while a range repeats, a repeat icon with the range.
 * Both lines start on the reading side.
 */
@Composable
internal fun PlayerTitle(
    title: String,
    reciter: Reciter?,
    repeatRange: IntRange?,
    onReciter: (Reciter) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier.heightIn(min = ReaderControlSize).padding(start = 16.dp, end = 4.dp),
        verticalArrangement = Arrangement.Center
    ) {
        Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis)
        val details = MaterialTheme.typography.bodySmall
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (reciter != null) {
                // The reciter's name opens the list of reciters, with a chevron to show it can be changed.
                var choosing by remember { mutableStateOf(false) }
                val description = stringResource(Res.string.current_choice, stringResource(Res.string.reciter), stringResource(reciter.label))
                val changeLabel = stringResource(Res.string.change_reciter)
                Box(Modifier.weight(1f, fill = false)) {
                    Row(
                        Modifier.clip(MaterialTheme.shapes.small)
                            .clickable(role = Role.Button, onClickLabel = changeLabel) { choosing = true }
                            .semantics { contentDescription = description }
                            .padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            stringResource(reciter.shortLabel),
                            Modifier.weight(1f, fill = false).clearAndSetSemantics {},
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = details
                        )
                        val size = with(LocalDensity.current) { details.lineHeight.toDp() }
                        Icon(
                            PlayerIcons.ExpandMore, contentDescription = null, Modifier.size(size),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    DismissOnBack(choosing) { choosing = false }
                    DropdownMenu(expanded = choosing, onDismissRequest = { choosing = false }) {
                        Reciter.entries.forEach { option ->
                            CheckedMenuItem(text = { Text(stringResource(option.label)) }, selected = option == reciter) {
                                choosing = false
                                onReciter(option)
                            }
                        }
                    }
                }
            }
            if (repeatRange != null) {
                val range = ayahRangeLabel(repeatRange.first, repeatRange.last)
                val description = if (repeatRange.first == repeatRange.last) stringResource(Res.string.repeat_active_ayah, range)
                    else stringResource(Res.string.repeat_active, range)
                Row(
                    Modifier.padding(start = if (reciter != null) 8.dp else 0.dp)
                        .clearAndSetSemantics { contentDescription = description },
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val size = with(LocalDensity.current) { details.lineHeight.toDp() }
                    Icon(PlayerIcons.Repeat, contentDescription = null, Modifier.size(size), tint = MaterialTheme.colorScheme.primary)
                    Text(
                        range,
                        Modifier.padding(start = 4.dp),
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        style = details
                    )
                }
            }
        }
    }
}

@Composable
internal fun RepeatPrompt(message: String, onCancel: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier.fillMaxWidth().padding(start = 16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        key(message) {
            Text(message, Modifier.weight(1f).verticalScroll(rememberScrollState()))
        }
        TextButton(onClick = onCancel) { Text(stringResource(Res.string.cancel)) }
    }
}

internal fun speedLabel(value: Float): String {
    val number = if (value % 1f == 0f) value.toInt().toString() else value.toString()
    return arabicDigits(number.replace('.', '٫')) + "×"
}

@Composable
internal fun SpeedText(value: Float) {
    Text(speedLabel(value), style = LocalTextStyle.current.copy(textDirection = TextDirection.Ltr))
}
