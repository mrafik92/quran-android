package io.github.mrafik92.quran

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private data class TajweedRule(
    val light: Color,
    val dark: Color,
    @StringRes val name: Int,
    @StringRes val hint: Int,
    val maddCounts: List<Int> = emptyList()
)

// QCF V4 CPAL light and dark swatches, with rule labels verified against the published V4 key.
private val TajweedRules = listOf(
    TajweedRule(Color(0xFFB50000), Color(0xFFE30000), R.string.tajweed_madd_lazim, R.string.tajweed_madd_lazim_hint, listOf(6)),
    TajweedRule(Color(0xFFF40000), Color(0xFFFF5E8E), R.string.tajweed_madd_muttasil, R.string.tajweed_madd_muttasil_hint, listOf(4, 5)),
    TajweedRule(Color(0xFFFF7B00), Color(0xFFFF8E3B), R.string.tajweed_madd_arid, R.string.tajweed_madd_arid_hint, listOf(2, 4, 6)),
    TajweedRule(Color(0xFFCE9E00), Color(0xFFFFC1E0), R.string.tajweed_madd_short, R.string.tajweed_madd_short_hint, listOf(2)),
    TajweedRule(Color(0xFF09B000), Color(0xFF26B55D), R.string.tajweed_ghunnah, R.string.tajweed_ghunnah_hint),
    TajweedRule(Color(0xFFA3A5A5), Color(0xFF999999), R.string.tajweed_silent, R.string.tajweed_silent_hint),
    TajweedRule(Color(0xFF3F48E6), Color(0xFF3C84D5), R.string.tajweed_tafkhim, R.string.tajweed_tafkhim_hint),
    TajweedRule(Color(0xFF2FADFF), Color(0xFF00DEFF), R.string.tajweed_qalqalah, R.string.tajweed_qalqalah_hint)
)

@Composable
internal fun TajweedToggle(checked: Boolean, onChange: (Boolean) -> Unit) {
    var showLegend by rememberSaveable { mutableStateOf(false) }
    val toggle = { onChange(!checked) }
    val openLegend = { showLegend = true }
    val colorsLabel = stringResource(R.string.tajweed_colors)
    val toggleLabel = stringResource(R.string.tajweed_toggle)
    val legendLabel = stringResource(R.string.tajweed_open_legend)
    Box(
        Modifier.size(48.dp)
            .clip(CircleShape)
            .combinedClickable(onLongClick = openLegend, onClick = toggle)
            .clearAndSetSemantics {
                contentDescription = colorsLabel
                role = Role.Switch
                toggleableState = if (checked) ToggleableState.On else ToggleableState.Off
                onClick(label = toggleLabel) { toggle(); true }
                onLongClick(label = legendLabel) { openLegend(); true }
            },
        contentAlignment = Alignment.Center
    ) {
        Box(
            Modifier.size(40.dp).background(
                if (checked) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent,
                CircleShape
            ),
            contentAlignment = Alignment.Center
        ) {
            Text(
                buildAnnotatedString {
                    withStyle(SpanStyle(color = if (checked) Color(0xFFD03A2B) else MushafGold)) { append("ت") }
                    withStyle(SpanStyle(color = if (checked) Color(0xFF2E9E44) else MushafGold)) { append("ج") }
                },
                fontSize = 19.sp,
                fontWeight = FontWeight.Bold
            )
        }
    }
    if (showLegend) TajweedLegendDialog { showLegend = false }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TajweedLegendDialog(onDismiss: () -> Unit) {
    val dark = LocalMushafPalette.current.dark
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text(stringResource(R.string.tajweed_legend)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    Text(
                        stringResource(R.string.tajweed_legend_intro),
                        style = MaterialTheme.typography.bodySmall
                    )
                    TajweedRules.forEach { rule ->
                        val hint = stringResource(rule.hint)
                        val color = if (dark) rule.dark else rule.light
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Top) {
                            Box(
                                Modifier.padding(top = 3.dp).size(14.dp)
                                    .background(color, CircleShape)
                                    .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f), CircleShape)
                            )
                            Column(Modifier.weight(1f)) {
                                Text(stringResource(rule.name), style = MaterialTheme.typography.titleSmall)
                                if (rule.maddCounts.isEmpty()) {
                                    Text(hint, style = MaterialTheme.typography.bodySmall)
                                } else {
                                    FlowRow(
                                        Modifier.clearAndSetSemantics { contentDescription = hint },
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                        verticalArrangement = Arrangement.spacedBy(3.dp)
                                    ) {
                                        rule.maddCounts.forEach { count -> MaddDuration(count, color) }
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.done)) } }
        )
    }
}

@Composable
private fun MaddDuration(count: Int, color: Color) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(arabicNumber(count), style = MaterialTheme.typography.labelMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            repeat(count) {
                Box(Modifier.size(width = 6.dp, height = 4.dp).background(color, CircleShape))
            }
        }
    }
}
