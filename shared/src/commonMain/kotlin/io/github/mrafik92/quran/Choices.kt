package io.github.mrafik92.quran

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.jetbrains.compose.resources.stringResource

/** A dropdown chip that names the selected option and reads as "[pickerLabel]: name". */
@Composable
fun <T> ChoiceChip(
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
    val description = stringResource(Res.string.current_choice, pickerLabel, name(selected))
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
    DismissOnBack(expanded, onDismiss)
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
fun CheckedMenuItem(text: @Composable () -> Unit, selected: Boolean, onClick: () -> Unit) {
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
