package io.github.mrafik92.quran

import android.graphics.Paint
import android.graphics.Typeface
import androidx.annotation.StringRes
import androidx.compose.foundation.Canvas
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
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.res.ResourcesCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private data class TajweedRule(
    val light: Color,
    val dark: Color,
    @StringRes val name: Int,
    @StringRes val hint: Int,
    /** A word on [TajweedExamplePage] (surah:ayah:word) whose only tajweed color is this rule's, and its text. */
    val example: String,
    val exampleText: String,
    val maddCounts: List<Int> = emptyList()
)

/** Page 50 (Al Imran 1-9) has a word for every rule below, so the legend loads a single page font. */
private const val TajweedExamplePage = 50

// QCF V4 CPAL light and dark swatches, with rule labels verified against the published V4 key. Each example word
// was checked against the page font's COLR layers to use no other rule color.
private val TajweedRules = listOf(
    TajweedRule(Color(0xFFB50000), Color(0xFFE30000), R.string.tajweed_madd_lazim, R.string.tajweed_madd_lazim_hint, "3:1:1", "الٓمٓ", listOf(6)),
    TajweedRule(Color(0xFFF40000), Color(0xFFFF5E8E), R.string.tajweed_madd_muttasil, R.string.tajweed_madd_muttasil_hint, "3:2:2", "لَآ", listOf(4, 5)),
    TajweedRule(Color(0xFFFF7B00), Color(0xFFFF8E3B), R.string.tajweed_madd_arid, R.string.tajweed_madd_arid_hint, "3:9:8", "فِيهِ", listOf(2, 4, 6)),
    TajweedRule(Color(0xFFCE9E00), Color(0xFFFFC1E0), R.string.tajweed_madd_short, R.string.tajweed_madd_short_hint, "3:7:37", "بِهِۦ", listOf(2)),
    TajweedRule(Color(0xFF09B000), Color(0xFF26B55D), R.string.tajweed_ghunnah, R.string.tajweed_ghunnah_hint, "3:5:1", "إِنَّ"),
    TajweedRule(Color(0xFFA3A5A5), Color(0xFF999999), R.string.tajweed_silent, R.string.tajweed_silent_hint, "3:6:2", "ٱلَّذِى"),
    TajweedRule(Color(0xFF3F48E6), Color(0xFF3C84D5), R.string.tajweed_tafkhim, R.string.tajweed_tafkhim_hint, "3:2:1", "ٱللَّهُ"),
    TajweedRule(Color(0xFF2FADFF), Color(0xFF00DEFF), R.string.tajweed_qalqalah, R.string.tajweed_qalqalah_hint, "3:8:8", "وَهَبْ")
)

/**
 * Toggle letter colors: tajweed red and green, darkened for the light container and lightened for the dark one.
 * Against secondaryContainer they are 4.79:1 and 4.52:1 in light (#EADBC0), 5.49:1 and 6.78:1 in dark (#3B3226).
 */
internal val ToggleRedLight = Color(0xFFB3261E)
internal val ToggleGreenLight = Color(0xFF1B7031)
internal val ToggleRedDark = Color(0xFFFF8A7A)
internal val ToggleGreenDark = Color(0xFF7FD08F)

@Composable
internal fun TajweedToggle(checked: Boolean, onLegend: () -> Unit = {}, onChange: (Boolean) -> Unit) {
    var showLegend by rememberSaveable { mutableStateOf(false) }
    val toggle = { onChange(!checked) }
    val openLegend = {
        showLegend = true
        onLegend()
    }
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
            val dark = LocalMushafPalette.current.dark
            val red = if (dark) ToggleRedDark else ToggleRedLight
            val green = if (dark) ToggleGreenDark else ToggleGreenLight
            Text(
                buildAnnotatedString {
                    withStyle(SpanStyle(color = if (checked) red else MushafGold)) { append("ت") }
                    withStyle(SpanStyle(color = if (checked) green else MushafGold)) { append("ج") }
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
internal fun TajweedLegendDialog(onDismiss: () -> Unit) {
    val dark = LocalMushafPalette.current.dark
    val context = LocalContext.current
    // Real mushaf words in the tajweed font, so each rule's color is seen as it appears on the page.
    val examples by produceState<TajweedExamples?>(null, dark) {
        value = withContext(Dispatchers.IO) {
            TajweedExamples(
                runCatching {
                    MadaniPage.read(context.assets, TajweedExamplePage, tajweed = true, dark, context.cacheDir)
                }.getOrNull()?.takeIf { it.tajweed }
            )
        }
    }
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
                            TajweedExample(rule, examples, color)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.done)) } }
        )
    }
}

/** Page [TajweedExamplePage] once loaded, or null inside when its tajweed font or layout is not available. */
private class TajweedExamples(page: MadaniPage?) {
    val font: Typeface? = page?.font
    val glyphs: Map<String, String> = page?.lines.orEmpty().filterIsInstance<MadaniLine.Text>()
        .flatMap { it.words }
        .associate { "${it.key.surah}:${it.key.ayah}:${it.position}" to it.glyphs }
}

/**
 * The rule's example word in its page's tajweed font, which paints its own colors. Without that font the word is
 * set in Amiri Quran entirely in the rule's color. Nothing is drawn until the page has been read.
 */
@Composable
private fun TajweedExample(rule: TajweedRule, examples: TajweedExamples?, color: Color) {
    val context = LocalContext.current
    val ink = MushafInk
    val glyphs = examples?.glyphs?.get(rule.example)?.takeIf { examples.font != null }
    val amiri = remember(context) { ResourcesCompat.getFont(context, R.font.amiri_quran) }
    val label = stringResource(R.string.tajweed_example, rule.exampleText)
    // The space is kept while the page loads, so the rows do not shift when the words appear.
    Canvas(Modifier.size(width = 80.dp, height = 48.dp).semantics { contentDescription = label }) {
        if (examples == null) return@Canvas
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = Paint.Align.CENTER
            if (glyphs != null) {
                typeface = examples.font
                this.color = ink.toArgb()
            } else {
                typeface = amiri
                this.color = color.toArgb()
            }
            textSize = 34.dp.toPx()
        }
        val text = glyphs ?: rule.exampleText
        val width = paint.measureText(text)
        if (width > size.width) paint.textSize *= size.width / width
        drawIntoCanvas { drawInkCentered(it.nativeCanvas, text, size.width / 2, size.height / 2, paint) }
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
