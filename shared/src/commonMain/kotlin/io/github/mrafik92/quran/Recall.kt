package io.github.mrafik92.quran

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.jetbrains.compose.resources.stringResource

/**
 * The page's practice controls, shown below the page while recall practice is on. Reciting and the two ways to
 * reveal sit together at the start, in the order they are reached for. Hiding the page again and ending practice
 * undo them, so they sit apart at the end as quieter icons.
 */
@Composable
fun RecallBar(practice: RecallPractice, order: List<WordRef>, modifier: Modifier = Modifier) {
    val anyHidden = practice.nextHidden(order) != null
    val anyRevealed = order.any { !practice.isHidden(it) }
    Column(modifier.fillMaxWidth()) {
        practice.recitation?.let { recitation ->
            recitation.debugPanel?.invoke()
        }
        // As tall as the reader's bottom slot, which makes way for these controls while it is idle.
        Row(Modifier.fillMaxWidth().heightIn(min = playerSlotHeight()), verticalAlignment = Alignment.CenterVertically) {
            practice.recitation?.let { recitation ->
                ReciteButton(
                    recitation.state,
                    onStart = { practice.nextHidden(order)?.let(recitation.onStart) },
                    onStop = recitation.onStop,
                    onDenied = recitation.onDenied
                )
            }
            Row(Modifier.weight(1f)) {
                // While listening, the next word is a prompt for a reciter who is stuck.
                val next = if (practice.recitation?.state == RecitationState.Listening) Res.string.recite_prompt else Res.string.reveal_next_word
                RecallButton(stringResource(next), anyHidden, Modifier.weight(1f, fill = false)) { practice.revealNext(order) }
                RecallButton(stringResource(Res.string.reveal_rest_of_ayah), anyHidden, Modifier.weight(1f, fill = false)) {
                    practice.revealAyah(order)
                }
            }
            val quiet = IconButtonDefaults.iconButtonColors(contentColor = MaterialTheme.colorScheme.onSurfaceVariant)
            IconButton(onClick = { practice.hideAgain(order) }, enabled = anyRevealed, colors = quiet) {
                Icon(PlayerIcons.HideWording, stringResource(Res.string.hide_page_again))
            }
            IconButton(onClick = practice.onExit, colors = quiet) {
                Icon(PlayerIcons.Close, stringResource(Res.string.end_practice))
            }
        }
    }
}

@Composable
private fun RecallButton(label: String, enabled: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    // Narrower sides than the default, so the labels fit whole at larger text sizes.
    TextButton(onClick = onClick, enabled = enabled, modifier = modifier, contentPadding = PaddingValues(horizontal = 8.dp)) {
        Text(label, color = if (enabled) MushafGold else MushafGold.copy(alpha = 0.38f), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** The page's start and stop control for recitation, asking for the microphone first when needed. */
@Composable
fun ReciteButton(state: RecitationState, onStart: () -> Unit, onStop: () -> Unit, onDenied: () -> Unit) {
    val microphone = LocalQuranPlatform.current.microphone
    var explaining by remember { mutableStateOf(false) }
    val request = microphone.rememberRequest { granted -> if (granted) onStart() else onDenied() }
    val listening = state == RecitationState.Listening
    IconToggleButton(
        checked = state != RecitationState.Idle,
        onCheckedChange = { start ->
            when {
                !start -> onStop()
                microphone.granted() -> onStart()
                else -> explaining = true
            }
        },
        colors = IconButtonDefaults.iconToggleButtonColors(
            containerColor = Color.Transparent,
            checkedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
            contentColor = MushafGold,
            checkedContentColor = MushafGold
        )
    ) {
        Box(contentAlignment = Alignment.Center) {
            if (state == RecitationState.Preparing) CircularProgressIndicator(Modifier.size(24.dp), color = MushafGold, strokeWidth = 2.dp)
            else Icon(PlayerIcons.Mic, stringResource(if (listening) Res.string.recite_stop else Res.string.recite))
        }
    }
    if (explaining) {
        DismissOnBack { explaining = false }
        AlertDialog(
            onDismissRequest = { explaining = false },
            title = { Text(stringResource(Res.string.mic_rationale_title)) },
            text = { Text(stringResource(Res.string.mic_rationale)) },
            confirmButton = {
                TextButton(onClick = {
                    explaining = false
                    request()
                }) { Text(stringResource(Res.string.continue_action)) }
            },
            dismissButton = { TextButton(onClick = { explaining = false }) { Text(stringResource(Res.string.cancel)) } }
        )
    }
}
