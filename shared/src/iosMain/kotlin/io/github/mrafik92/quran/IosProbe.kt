package io.github.mrafik92.quran

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.platform.Font
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.ComposeUIViewController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import platform.Foundation.NSProcessInfo
import platform.UIKit.UIViewController
import kotlin.math.min

/*
 * TEMPORARY: a probe screen that proves the iOS build chain, the bundled assets and Arabic text rendering, before
 * the real interface moves to shared code. Delete this file once the shared UI is hosted instead.
 */

private val Paper = Color(0xFFFBF6ED)
private val Ink = Color(0xFF211A13)
private val Gold = Color(0xFF795D34)

private val ProbeColors = lightColorScheme(
    primary = Color(0xFF285941),
    background = Paper,
    onBackground = Ink,
    surface = Paper,
    onSurface = Ink,
    secondary = Gold,
    outlineVariant = Color(0xFFE2D6C2)
)

/** The Swift app's root view controller. Launch with `-probe page2` or `-probe page50` to open on a page. */
@Suppress("FunctionName", "unused")
fun MainViewController(): UIViewController = ComposeUIViewController { IosProbe(initialTab()) }

private fun initialTab(): Int {
    val arguments = NSProcessInfo.processInfo.arguments.map { it as String }
    return when (arguments.getOrNull(arguments.indexOf("-probe") + 1)) {
        "page2" -> 1
        "page50" -> 2
        else -> 0
    }
}

private class ProbeData(
    val quran: Quran,
    val amiri: FontFamily,
    val pages: Map<Int, ProbePage?>,
    val offline: String
)

private class ProbePage(val lines: List<ProbeLine>, val font: FontFamily, val tajweed: Boolean)

private sealed interface ProbeLine {
    class Text(val words: List<String>, val centered: Boolean) : ProbeLine
    class Heading(val surah: Int) : ProbeLine
    data object Basmala : ProbeLine
}

private fun readProbePage(assets: IosAssets, page: Int, tajweed: Boolean): ProbePage? {
    val json = assets.readBytes("madani-local/page-${page.toString().padStart(3, '0')}.json")?.decodeToString()
        ?: return null
    val fontPath = "madani-local/tajweed/p$page.ttf".takeIf { tajweed && assets.exists(it) } ?: "madani-local/p$page.ttf"
    val font = assets.readBytes(fontPath) ?: return null
    val lines = Json.parseToJsonElement(json).jsonObject.getValue("lines").jsonArray.mapNotNull { element ->
        val line = element.jsonObject
        when (line.getValue("type").jsonPrimitive.content) {
            "text" -> ProbeLine.Text(
                line.getValue("words").jsonArray.map { it.jsonObject.getValue("qpcV2").jsonPrimitive.content },
                line["centered"]?.jsonPrimitive?.boolean == true
            )
            "surah_name" -> ProbeLine.Heading(line.getValue("decor").jsonObject.getValue("surah").jsonPrimitive.int)
            "basmallah" -> ProbeLine.Basmala
            else -> null
        }
    }
    return ProbePage(lines, FontFamily(Font("page-$page-$tajweed", font)), fontPath.contains("/tajweed/"))
}

private fun loadProbe(): ProbeData {
    val assets = IosAssets()
    val hasTajweed = assets.exists("madani-local/tajweed/p1.ttf")
    val quran = Quran.load(assets, hasTajweed)
    val amiri = FontFamily(Font("amiri-quran", checkNotNull(bundledFont("amiri_quran.ttf")) { "Amiri is not bundled" }))
    val offline = offlineDirectory()
    val pages = mapOf(2 to readProbePage(assets, 2, false), 50 to readProbePage(assets, 50, true))
    return ProbeData(quran, amiri, pages, offline.segments.takeLast(3).joinToString("/"))
}

@Composable
private fun IosProbe(initialTab: Int) {
    MaterialTheme(colorScheme = ProbeColors) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
            val loaded by produceState<Result<ProbeData>?>(null) {
                value = withContext(Dispatchers.IO) { runCatching(::loadProbe) }
            }
            Column(Modifier.fillMaxSize().background(Paper).windowInsetsPadding(WindowInsets.safeDrawing)) {
                val result = loaded
                when {
                    result == null -> Text("جارٍ التحميل…", Modifier.padding(24.dp))
                    result.isFailure -> Text(
                        "تعذّر التحميل: ${result.exceptionOrNull()}", Modifier.padding(24.dp), color = Color.Red
                    )
                    else -> ProbeTabs(result.getOrThrow(), initialTab)
                }
            }
        }
    }
}

@Composable
private fun ProbeTabs(data: ProbeData, initialTab: Int) {
    var tab by remember { mutableIntStateOf(initialTab) }
    TabRow(selectedTabIndex = tab, containerColor = Paper, contentColor = Gold) {
        listOf("السور", "صفحة ٢", "صفحة ٥٠ بالتجويد").forEachIndexed { index, title ->
            Tab(selected = tab == index, onClick = { tab = index }, text = { Text(title) })
        }
    }
    when (tab) {
        0 -> SurahList(data)
        1 -> ProbePageView(data, 2)
        else -> ProbePageView(data, 50)
    }
}

@Composable
private fun SurahList(data: ProbeData) {
    val quran = data.quran
    val page49 = quran.pages[48].first().key
    LazyColumn(Modifier.fillMaxSize()) {
        item {
            Text(
                "القرآن الكريم — تجربة iOS",
                Modifier.fillMaxWidth().padding(top = 16.dp, start = 16.dp, end = 16.dp),
                style = MaterialTheme.typography.titleLarge
            )
            Text(
                "صفحة ٤٩ تبدأ عند $page49 · ${quran.pages.size} صفحة · التجويد ${if (quran.hasTajweed) "متوفر" else "غير متوفر"}",
                Modifier.fillMaxWidth().padding(16.dp),
                style = MaterialTheme.typography.bodyMedium,
                color = Gold
            )
            Text(
                "التخزين: ${data.offline}",
                Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                style = MaterialTheme.typography.bodySmall,
                color = Gold
            )
        }
        items(quran.surahs, key = { it.number }) { surah ->
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    Modifier.size(36.dp).clip(CircleShape).background(Color(0xFFEEE2D0)),
                    contentAlignment = Alignment.Center
                ) {
                    Text(surah.number.toString(), style = MaterialTheme.typography.labelLarge, color = Gold)
                }
                Column(Modifier.weight(1f)) {
                    Text(surah.arabic, fontFamily = data.amiri, fontSize = 22.sp, lineHeight = 36.sp)
                    Text(
                        "${surah.name} · ${surah.count} آية · ${if (surah.revelation == "Meccan") "مكية" else "مدنية"}",
                        style = MaterialTheme.typography.bodySmall,
                        color = Gold
                    )
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        }
    }
}

@Composable
private fun ProbePageView(data: ProbeData, number: Int) {
    val page = data.pages[number]
    if (page == null) {
        Text("لا توجد خطوط المصحف المحلية لصفحة $number", Modifier.padding(24.dp))
        return
    }
    val measurer = rememberTextMeasurer(cacheSize = 256)
    val basmala = data.quran.verses.getValue(1).first().text
    Column(Modifier.fillMaxSize()) {
        Canvas(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 8.dp, vertical = 12.dp)) {
            drawProbePage(page, measurer, data, basmala)
        }
        Text(
            if (page.tajweed) "صفحة $number بخط التجويد (COLRv1)" else "صفحة $number بخط QCF V2",
            Modifier.fillMaxWidth().padding(8.dp),
            textAlign = TextAlign.Center,
            style = MaterialTheme.typography.labelMedium,
            color = Gold
        )
    }
}

/** A cut-down copy of Android's `layoutPage`: words spread to the full width, or centred on short lines. */
private fun DrawScope.drawProbePage(page: ProbePage, measurer: TextMeasurer, data: ProbeData, basmala: String) {
    val width = size.width
    val lineHeight = min(size.height / 15f, width / 7.6f)
    val topInset = (size.height - lineHeight * page.lines.size) / 2f
    val edge = width * 0.005f
    val textWidth = width - edge * 2
    var textSize = min(lineHeight, width / 9.1f) * 0.86f

    fun measure(text: String, family: FontFamily, px: Float): TextLayoutResult = measurer.measure(
        text, TextStyle(fontFamily = family, fontSize = (px / density / fontScale).sp, color = Ink)
    )
    // Measure at a reference size and scale, as widths are linear in the text size.
    val reference = textSize
    val wordWidths = page.lines.filterIsInstance<ProbeLine.Text>().associateWith { line ->
        line.words.map { measure(it, page.font, reference).size.width.toFloat() }
    }
    fun naturalWidth(line: ProbeLine.Text, px: Float) =
        wordWidths.getValue(line).sum() * px / reference + (line.words.size - 1) * px * 0.085f
    val textLines = wordWidths.keys
    val typical = textLines.filterNot { it.centered }.map { naturalWidth(it, textSize) }.sorted()
        .let { if (it.isEmpty()) textLines.maxOf { line -> naturalWidth(line, textSize) } else it[it.size / 2] }
    textSize *= min(1f, textWidth / typical)

    page.lines.forEachIndexed { index, line ->
        val top = topInset + index * lineHeight
        when (line) {
            is ProbeLine.Heading -> drawCentered(
                measure("سورة ${data.quran.surahs[line.surah - 1].arabic}", data.amiri, textSize * 0.8f),
                width, top, lineHeight
            )
            ProbeLine.Basmala -> drawCentered(measure(basmala, data.amiri, textSize * 0.75f), width, top, lineHeight)
            is ProbeLine.Text -> {
                val scale = min(1f, textWidth / naturalWidth(line, textSize))
                val layouts = line.words.map { measure(it, page.font, textSize) }
                val widths = layouts.map { it.size.width * scale }
                val spread = !line.centered && widths.size > 1
                val gap = if (spread) (textWidth - widths.sum()) / (widths.size - 1) else textSize * 0.095f
                var right = if (spread) width - edge else (width + widths.sum() + gap * (widths.size - 1)) / 2
                layouts.forEachIndexed { wordIndex, layout ->
                    val left = right - widths[wordIndex]
                    val y = top + (lineHeight - layout.size.height * scale) / 2
                    scale(scale, scale, pivot = Offset(left, y)) { drawText(layout, topLeft = Offset(left, y)) }
                    right = left - gap
                }
            }
        }
    }
}

private fun DrawScope.drawCentered(layout: TextLayoutResult, width: Float, top: Float, lineHeight: Float) {
    drawText(layout, topLeft = Offset((width - layout.size.width) / 2, top + (lineHeight - layout.size.height) / 2))
}
