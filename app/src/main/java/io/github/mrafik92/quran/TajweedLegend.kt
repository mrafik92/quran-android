package io.github.mrafik92.quran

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
    val name: String,
    val hint: String,
    val maddCounts: List<Int> = emptyList()
)

// QCF V4 CPAL light and dark swatches, with rule labels verified against the published V4 key.
private val TajweedRules = listOf(
    TajweedRule(Color(0xFFB50000), Color(0xFFE30000), "المدّ اللازم", "يُمدّ ستّ حركات.", listOf(6)),
    TajweedRule(Color(0xFFF40000), Color(0xFFFF5E8E), "المدّ المتصل أو المنفصل", "يُمدّ أربع أو خمس حركات في هذه القراءة.", listOf(4, 5)),
    TajweedRule(Color(0xFFFF7B00), Color(0xFFFF8E3B), "العارض للسكون أو اللين عند الوقف", "يُمدّ حركتين أو أربعًا أو ستًّا.", listOf(2, 4, 6)),
    TajweedRule(Color(0xFFCE9E00), Color(0xFFFFC1E0), "مدّ حركتين", "يُمدّ حركتين.", listOf(2)),
    TajweedRule(Color(0xFF09B000), Color(0xFF26B55D), "الغنّة", "صوتٌ من الأنف بمقدار حركتين."),
    TajweedRule(Color(0xFFA3A5A5), Color(0xFF999999), "ما لا يُلفظ أو يُدغم", "يُترك عند الوصل أو يُدغم بلا غنّة."),
    TajweedRule(Color(0xFF3F48E6), Color(0xFF3C84D5), "التفخيم", "يُنطق الحرف مفخّمًا."),
    TajweedRule(Color(0xFF2FADFF), Color(0xFF00DEFF), "القلقلة", "نبرة خفيفة للحرف الساكن.")
)

@Composable
internal fun TajweedToggle(checked: Boolean, onChange: (Boolean) -> Unit) {
    var showLegend by rememberSaveable { mutableStateOf(false) }
    val toggle = { onChange(!checked) }
    val openLegend = { showLegend = true }
    Box(
        Modifier.size(48.dp)
            .clip(CircleShape)
            .combinedClickable(onLongClick = openLegend, onClick = toggle)
            .clearAndSetSemantics {
                contentDescription = "ألوان التجويد"
                role = Role.Switch
                toggleableState = if (checked) ToggleableState.On else ToggleableState.Off
                onClick(label = "تبديل ألوان التجويد") { toggle(); true }
                onLongClick(label = "عرض دليل ألوان التجويد") { openLegend(); true }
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
            title = { Text("دليل ألوان التجويد") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    Text(
                        "يمتدّ الصوت «آ، أُو، إِي» بمقدار حركة لكلّ شرطة.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    TajweedRules.forEach { rule ->
                        val color = if (dark) rule.dark else rule.light
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Top) {
                            Box(
                                Modifier.padding(top = 3.dp).size(14.dp)
                                    .background(color, CircleShape)
                                    .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f), CircleShape)
                            )
                            Column(Modifier.weight(1f)) {
                                Text(rule.name, style = MaterialTheme.typography.titleSmall)
                                if (rule.maddCounts.isEmpty()) {
                                    Text(rule.hint, style = MaterialTheme.typography.bodySmall)
                                } else {
                                    FlowRow(
                                        Modifier.clearAndSetSemantics { contentDescription = rule.hint },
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
            confirmButton = { TextButton(onClick = onDismiss) { Text("تمّ") } }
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
