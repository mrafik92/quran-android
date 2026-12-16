package io.github.mrafik92.quran

import org.jetbrains.compose.resources.StringResource
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.platform.LocalLayoutDirection
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.withContext

private data class TajweedRule(
    val light: Color,
    val dark: Color,
    val name: StringResource,
    val hint: StringResource,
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
    TajweedRule(Color(0xFFB50000), Color(0xFFE30000), Res.string.tajweed_madd_lazim, Res.string.tajweed_madd_lazim_hint, "3:1:1", "الٓمٓ", listOf(6)),
    TajweedRule(Color(0xFFF40000), Color(0xFFFF5E8E), Res.string.tajweed_madd_muttasil, Res.string.tajweed_madd_muttasil_hint, "3:2:2", "لَآ", listOf(4, 5)),
    TajweedRule(Color(0xFFFF7B00), Color(0xFFFF8E3B), Res.string.tajweed_madd_arid, Res.string.tajweed_madd_arid_hint, "3:9:8", "فِيهِ", listOf(2, 4, 6)),
    TajweedRule(Color(0xFFCE9E00), Color(0xFFFFC1E0), Res.string.tajweed_madd_short, Res.string.tajweed_madd_short_hint, "3:7:37", "بِهِۦ", listOf(2)),
    TajweedRule(Color(0xFF09B000), Color(0xFF26B55D), Res.string.tajweed_ghunnah, Res.string.tajweed_ghunnah_hint, "3:5:1", "إِنَّ"),
    TajweedRule(Color(0xFFA3A5A5), Color(0xFF999999), Res.string.tajweed_silent, Res.string.tajweed_silent_hint, "3:6:2", "ٱلَّذِى"),
    TajweedRule(Color(0xFF3F48E6), Color(0xFF3C84D5), Res.string.tajweed_tafkhim, Res.string.tajweed_tafkhim_hint, "3:2:1", "ٱللَّهُ"),
    TajweedRule(Color(0xFF2FADFF), Color(0xFF00DEFF), Res.string.tajweed_qalqalah, Res.string.tajweed_qalqalah_hint, "3:8:8", "وَهَبْ")
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TajweedLegendDialog(onDismiss: () -> Unit) {
    val dark = LocalMushafPalette.current.dark
    val platform = LocalQuranPlatform.current
    val fonts = LocalFontFamilyResolver.current
    // Real mushaf words in the tajweed font, so each rule's color is seen as it appears on the page.
    val examples by produceState<TajweedExamples?>(null, dark) {
        value = withContext(IoDispatcher) {
            TajweedExamples(
                runCatching {
                    MadaniPage.read(platform.assets, platform.pageFonts, TajweedExamplePage, tajweed = true, dark)
                        ?.also { it.font.resolverOr(fonts).preload(it.font.family) }
                }.getOrNull()?.takeIf { it.tajweed }
            )
        }
    }
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        DismissOnBack(onDismiss = onDismiss)
        AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text(stringResource(Res.string.tajweed_legend)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    Text(
                        stringResource(Res.string.tajweed_legend_intro),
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
            confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.done)) } }
        )
    }
}

/** Page [TajweedExamplePage] once loaded, or null inside when its tajweed font or layout is not available. */
private class TajweedExamples(page: MadaniPage?) {
    val font: PageFont? = page?.font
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
    val ink = MushafInk
    val glyphs = examples?.glyphs?.get(rule.example)?.takeIf { examples.font != null }
    val pageFont = examples?.font?.takeIf { glyphs != null }
    val text = rememberGlyphText(
        pageFont?.family ?: QuranCalligraphy,
        resolver = pageFont?.layoutResolver ?: LocalFontFamilyResolver.current
    )
    val label = stringResource(Res.string.tajweed_example, rule.exampleText)
    // The space is kept while the page loads, so the rows do not shift when the words appear.
    Canvas(Modifier.size(width = 80.dp, height = 48.dp).semantics { contentDescription = label }) {
        if (examples == null) return@Canvas
        val example = glyphs ?: rule.exampleText
        var textSize = 34.dp.toPx()
        val width = text.width(example, textSize)
        if (width > size.width) textSize *= size.width / width
        drawInkCentered(text, example, textSize, size.width / 2, size.height / 2, if (glyphs != null) ink else color)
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
