package io.github.mrafik92.quran

import okio.FileNotFoundException
import okio.Source
import okio.buffer
import okio.use

/** The files bundled with the app: the APK's assets on Android, the app bundle's resources on Apple platforms. */
fun interface AppAssets {
    /** The asset at [path], or null when this build doesn't include it, as with the local Madani files. */
    fun open(path: String): Source?
}

/** Reads [path] a line at a time. A missing asset fails, as only optional assets are opened with [AppAssets.open]. */
fun <T> AppAssets.useLines(path: String, block: (Sequence<String>) -> T): T =
    (open(path) ?: throw FileNotFoundException(path)).useLines(block)

/** Reads [path] a line at a time, or returns null when the asset is missing. */
fun <T : Any> AppAssets.useLinesOrNull(path: String, block: (Sequence<String>) -> T): T? =
    open(path)?.useLines(block)

private fun <T> Source.useLines(block: (Sequence<String>) -> T): T =
    buffer().use { source -> block(generateSequence { source.readUtf8Line() }) }

fun AppAssets.readText(path: String): String =
    (open(path) ?: throw FileNotFoundException(path)).buffer().use { it.readUtf8() }

/** A start tag and its attributes, entities decoded. */
internal class XmlTag(val name: String, val attributes: Map<String, String>) {
    fun attribute(name: String): String = attributes[name] ?: error("<${this.name}> has no $name")
}

/**
 * The start tags of [xml] in order, which is all Tanzil's quran-data.xml carries: its data is in attributes, and
 * no element has text. Comments, processing instructions and declarations are skipped.
 */
internal fun xmlStartTags(xml: String): Sequence<XmlTag> = sequence {
    var index = 0
    while (true) {
        val open = xml.indexOf('<', index)
        if (open < 0) break
        when {
            xml.startsWith("<!--", open) -> index = xml.indexOf("-->", open + 4).also { check(it >= 0) } + 3
            xml.startsWith("<?", open) -> index = xml.indexOf("?>", open + 2).also { check(it >= 0) } + 2
            xml.startsWith("<!", open) || xml.startsWith("</", open) -> index = xml.indexOf('>', open).also { check(it >= 0) } + 1
            else -> {
                var position = open + 1
                while (position < xml.length && !xml[position].isXmlSpace() && xml[position] != '>' && xml[position] != '/') position++
                val name = xml.substring(open + 1, position)
                val attributes = linkedMapOf<String, String>()
                while (true) {
                    while (position < xml.length && xml[position].isXmlSpace()) position++
                    check(position < xml.length) { "Unclosed <$name>" }
                    if (xml[position] == '>' || xml[position] == '/') break
                    val equals = xml.indexOf('=', position).also { check(it >= 0) }
                    val attribute = xml.substring(position, equals).trim()
                    var quote = equals + 1
                    while (xml[quote].isXmlSpace()) quote++
                    val mark = xml[quote].also { check(it == '"' || it == '\'') }
                    val end = xml.indexOf(mark, quote + 1).also { check(it >= 0) }
                    attributes[attribute] = decodeXmlEntities(xml.substring(quote + 1, end))
                    position = end + 1
                }
                index = xml.indexOf('>', position).also { check(it >= 0) } + 1
                yield(XmlTag(name, attributes))
            }
        }
    }
}

private fun Char.isXmlSpace() = this == ' ' || this == '\t' || this == '\n' || this == '\r'

private fun decodeXmlEntities(text: String): String {
    if ('&' !in text) return text
    return buildString {
        var index = 0
        while (index < text.length) {
            val char = text[index]
            if (char != '&') {
                append(char)
                index++
                continue
            }
            val end = text.indexOf(';', index).also { check(it > index) { "Bad entity in $text" } }
            when (val entity = text.substring(index + 1, end)) {
                "amp" -> append('&')
                "lt" -> append('<')
                "gt" -> append('>')
                "quot" -> append('"')
                "apos" -> append('\'')
                else -> {
                    check(entity.startsWith('#')) { "Unknown entity &$entity;" }
                    val code = if (entity.startsWith("#x")) entity.drop(2).toInt(16) else entity.drop(1).toInt()
                    if (code > 0xFFFF) {
                        val offset = code - 0x10000
                        append((0xD800 + (offset shr 10)).toChar()).append((0xDC00 + (offset and 0x3FF)).toChar())
                    } else {
                        append(code.toChar())
                    }
                }
            }
            index = end + 1
        }
    }
}

/** The surahs and the juz, page and hizb quarter starts in Tanzil's quran-data.xml. */
class QuranMetadata(
    val surahs: List<Surah>,
    val juzStarts: List<VerseKey>,
    val pageStarts: List<VerseKey>,
    val quarters: List<VerseKey>
)

private fun XmlTag.surah(): Surah {
    val number = attribute("index").toInt()
    return Surah(
        number,
        SurahTransliterations[number - 1],
        attribute("name"),
        attribute("ayas").toInt(),
        attributes["type"].orEmpty(),
        tanzilName = attribute("tname")
    )
}

private fun XmlTag.start() = VerseKey(attribute("sura").toInt(), attribute("aya").toInt())

fun parseQuranMetadata(xml: String): QuranMetadata {
    val surahs = mutableListOf<Surah>()
    val juzStarts = mutableListOf<VerseKey>()
    val pageStarts = mutableListOf<VerseKey>()
    val quarters = mutableListOf<VerseKey>()
    for (tag in xmlStartTags(xml)) {
        when (tag.name) {
            "sura" -> surahs += tag.surah()
            "juz" -> juzStarts += tag.start()
            "page" -> pageStarts += tag.start()
            "quarter" -> quarters += tag.start()
        }
    }
    return QuranMetadata(surahs, juzStarts, pageStarts, quarters)
}

private const val QuranDataAsset = "quran-data.xml"

/** The 114 surahs alone, for callers such as the car's browse list and downloads that don't need the text. */
fun loadSurahs(assets: AppAssets): List<Surah> =
    xmlStartTags(assets.readText(QuranDataAsset)).filter { it.name == "sura" }.map { it.surah() }.toList()
        .also { check(it.size == 114) }

/** The passage shading of the Qur'an QA 2023 passage collection, when this build includes it. */
fun readPassageShading(assets: AppAssets): Set<VerseKey>? =
    assets.useLinesOrNull("thematic-local/QQA23_TaskA_QPC_v1.1.tsv", ::passageShading)

/**
 * Reads the Quran from the bundled Tanzil files and the local Madani layout, when it is present. [hasTajweed]
 * says whether the local tajweed page fonts are there.
 */
fun Quran.Companion.load(assets: AppAssets, hasTajweed: Boolean): Quran {
    val metadata = parseQuranMetadata(assets.readText(QuranDataAsset))
    val madaniPageStarts = assets.useLinesOrNull("madani-local/page-starts.txt") { Quran.pageStarts(it) }
    return assets.useLines("quran-uthmani.txt") { lines ->
        Quran.assemble(
            metadata.surahs, metadata.juzStarts, metadata.pageStarts, metadata.quarters, lines, madaniPageStarts,
            readPassageShading(assets), hasTajweed
        )
    }
}
