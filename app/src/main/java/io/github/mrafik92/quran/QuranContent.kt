package io.github.mrafik92.quran

import android.content.res.AssetManager
import android.util.Xml
import androidx.annotation.StringRes
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import java.io.FileNotFoundException

data class VerseKey(val surah: Int, val ayah: Int) {
    override fun toString() = "$surah:$ayah"

    val hasStandaloneBasmala get() = ayah == 1 && surah != 1 && surah != 9

    companion object {
        fun parse(value: String): VerseKey? {
            val (surah, ayah) = value.split(':').takeIf { it.size == 2 } ?: return null
            return VerseKey(surah.toIntOrNull() ?: return null, ayah.toIntOrNull() ?: return null)
        }
    }
}

private val TanzilBasmalaPrefix = Regex("^بّ?ِسْمِ ٱللَّهِ ٱلرَّحْمَـٰنِ ٱلرَّحِيمِ ")

data class Verse(val key: VerseKey, val text: String) {
    companion object {
        internal fun fromTanzilLine(line: String): Verse {
            val (surah, ayah, sourceText) = line.split('|', limit = 3)
            val key = VerseKey(surah.toInt(), ayah.toInt())
            // Tanzil prepends the opening basmala to ayah 1, with a shadda on the first letter in two surahs.
            val text = if (key.hasStandaloneBasmala) sourceText.replaceFirst(TanzilBasmalaPrefix, "") else sourceText
            return Verse(key, text)
        }
    }
}
/** [name] is the display transliteration; [tanzilName] keeps Tanzil's `tname` spelling for search. */
data class Surah(
    val number: Int,
    val name: String,
    val arabic: String,
    val count: Int,
    val revelation: String = "",
    val tanzilName: String = name
)
private fun XmlPullParser.surah(): Surah {
    val number = getAttributeValue(null, "index").toInt()
    return Surah(
        number,
        SurahTransliterations[number - 1],
        getAttributeValue(null, "name"),
        getAttributeValue(null, "ayas").toInt(),
        getAttributeValue(null, "type").orEmpty(),
        tanzilName = getAttributeValue(null, "tname")
    )
}

/** The 114 surahs alone, for callers such as the car's browse list that don't need the text or the pages. */
fun loadSurahs(assets: AssetManager): List<Surah> = assets.open("quran-data.xml").use { input ->
    val xml = Xml.newPullParser()
    xml.setInput(input, "UTF-8")
    buildList {
        while (xml.next() != XmlPullParser.END_DOCUMENT) {
            if (xml.eventType == XmlPullParser.START_TAG && xml.name == "sura") add(xml.surah())
        }
    }.also { check(it.size == 114) }
}

data class Quran(
    val surahs: List<Surah>,
    val juzStarts: List<VerseKey>,
    val verses: Map<Int, List<Verse>>,
    val pages: List<List<Verse>>,
    val shadedPassages: Set<VerseKey>?,
    val hasTajweed: Boolean,
    /** The 240 hizb quarter starts, in order. Index 0 is 1:1. */
    val quarters: List<VerseKey>
) {
    private val quarterNumbers = quarters.withIndex().associate { (index, key) -> key to index }

    internal fun quarterIndex(key: VerseKey) = quarterNumbers[key]?.takeIf { it > 0 }

    private val pageNumbers = buildMap {
        pages.forEachIndexed { index, page -> page.forEach { put(it.key, index) } }
    }

    fun pageIndex(key: VerseKey) = pageNumbers.getValue(key)

    companion object {
        fun load(assets: AssetManager): Quran {
            val chapters = mutableListOf<Surah>()
            val juzStarts = mutableListOf<VerseKey>()
            val pageStarts = mutableListOf<VerseKey>()
            val quarters = mutableListOf<VerseKey>()
            assets.open("quran-data.xml").use { input ->
                val xml = Xml.newPullParser()
                xml.setInput(input, "UTF-8")
                while (xml.next() != XmlPullParser.END_DOCUMENT) {
                    if (xml.eventType != XmlPullParser.START_TAG) continue
                    when (xml.name) {
                        "sura" -> chapters += xml.surah()
                        "juz", "page", "quarter" -> when (xml.name) {
                            "juz" -> juzStarts
                            "page" -> pageStarts
                            else -> quarters
                        } += VerseKey(
                            xml.getAttributeValue(null, "sura").toInt(),
                            xml.getAttributeValue(null, "aya").toInt()
                        )
                    }
                }
            }
            val verses = assets.open("quran-uthmani.txt").bufferedReader().useLines { lines ->
                lines.filter { it.firstOrNull()?.isDigit() == true }
                    .map(Verse::fromTanzilLine)
                    .groupBy { it.key.surah }
            }
            check(chapters.size == 114 && juzStarts.size == 30 && quarters.size == 240)
            check(chapters.all { surah ->
                verses[surah.number]?.map { it.key.ayah } == (1..surah.count).toList()
            })
            val orderedVerses = chapters.flatMap { verses.getValue(it.number) }
            val offsets = orderedVerses.mapIndexed { index, verse -> verse.key to index }.toMap()
            val activePageStarts = try {
                assets.open("madani-local/page-starts.txt").bufferedReader().useLines { lines ->
                    lines.map { line ->
                        val (surah, ayah) = line.split(':')
                        VerseKey(surah.toInt(), ayah.toInt())
                    }.toList()
                }
            } catch (_: FileNotFoundException) {
                pageStarts
            }
            val boundaries = activePageStarts.map(offsets::getValue) + orderedVerses.size
            check(activePageStarts.size == 604 && boundaries.first() == 0)
            val pages = boundaries.zipWithNext { start, end ->
                check(end > start)
                orderedVerses.subList(start, end)
            }
            return Quran(chapters, juzStarts, verses, pages, readPassageShading(assets), MadaniPage.hasTajweed(assets), quarters)
        }
    }
}

/** Where an edition's text comes from. */
enum class EditionProvider(
    /**
     * How long a saved copy of this provider's text is used before it is read again online, or null when it
     * never needs to be. Quran Foundation's developer terms cap stored API content at one week.
     */
    val refreshAfter: Long? = null
) {
    QuranEnc,
    QuranCom(refreshAfter = 7 * 24 * 60 * 60 * 1000L)
}

enum class Edition(
    @StringRes val label: Int,
    val key: String,
    val version: String,
    @StringRes val englishCredit: Int? = null,
    val isTafseer: Boolean = false,
    val provider: EditionProvider = EditionProvider.QuranEnc,
    /** The Quran.com tafsir resource, for [EditionProvider.QuranCom] editions. */
    private val quranComId: Int = 0
) {
    ROWWAD(R.string.edition_rowwad, "english_rwwad", "1.0.21", R.string.translation_rowwad_attribution),
    NOOR(R.string.edition_noor, "english_saheeh", "1.1.2", R.string.translation_noor_attribution),
    MUYASSAR(R.string.edition_muyassar, "arabic_moyassar", "1.0.1", isTafseer = true),
    MUKHTASAR(R.string.edition_mukhtasar, "arabic_mokhtasar", "1.0.0", isTafseer = true),
    YASEER(R.string.edition_yaseer, "arabic_yaseer", "1.0.22", isTafseer = true),
    NAFAHAT(R.string.edition_nafahat, "arabic_nafahat", "1.0.0", isTafseer = true),
    IBN_KATHIR(
        R.string.edition_ibn_kathir, "ar-tafsir-ibn-kathir", "", isTafseer = true,
        provider = EditionProvider.QuranCom, quranComId = 14
    );

    companion object {
        val tafseers get() = entries.filter { it.isTafseer }
        val translations get() = entries.filterNot { it.isTafseer }
    }

    val source get() = when (provider) {
        EditionProvider.QuranEnc -> "https://quranenc.com/en/browse/$key"
        EditionProvider.QuranCom -> "https://quran.com/1:1/tafsirs/$key"
    }

    /**
     * The surah's notes by ayah. QuranEnc has a note for every ayah. Quran.com leaves out ayat its source
     * explains nowhere on their own, so those have no entry.
     */
    fun read(surah: Surah): Map<Int, StudyNote> = when (provider) {
        EditionProvider.QuranEnc -> readQuranEnc(surah)
        EditionProvider.QuranCom -> readQuranCom(surah)
    }

    private fun readQuranEnc(surah: Surah): Map<Int, StudyNote> {
        val results = JSONObject(fetchText("https://quranenc.com/api/v1/translation/sura/$key/${surah.number}"))
            .getJSONArray("result")
        val notes = buildMap {
            for (index in 0 until results.length()) {
                val row = results.getJSONObject(index)
                check(row.getInt("sura") == surah.number)
                val footnotes = if (row.isNull("footnotes")) "" else row.getString("footnotes")
                put(row.getInt("aya"), StudyNote(row.getString("translation"), footnotes))
            }
        }
        check(notes.keys == (1..surah.count).toSet())
        return notes
    }

    private fun readQuranCom(surah: Surah): Map<Int, StudyNote> {
        val response = JSONObject(
            fetchText("https://api.quran.com/api/v4/tafsirs/$quranComId/by_chapter/${surah.number}?per_page=${surah.count}")
        )
        check(response.getJSONObject("pagination").getInt("total_pages") == 1)
        val rows = response.getJSONArray("tafsirs")
        return quranComNotes((0 until rows.length()).map { index ->
            val row = rows.getJSONObject(index)
            val key = checkNotNull(VerseKey.parse(row.getString("verse_key")))
            check(key.surah == surah.number && key.ayah in 1..surah.count)
            key.ayah to row.getString("text")
        })
    }
}

data class StudyNote(val text: String, val footnotes: String)

/**
 * Builds notes from Quran.com's HTML tafsir rows. Quran.com gives a commentary that covers several ayat with the
 * first of them and an empty text for the rest, so an empty row repeats the note above it, the way QuranEnc does.
 */
internal fun quranComNotes(rows: List<Pair<Int, String>>): Map<Int, StudyNote> {
    val notes = sortedMapOf<Int, StudyNote>()
    rows.sortedBy { it.first }.forEach { (ayah, html) ->
        val text = htmlParagraphs(html)
        val note = if (text.isNotBlank()) StudyNote(text, "") else notes[ayah - 1]
        if (note != null) notes[ayah] = note
    }
    return notes
}

private val ParagraphBreak = Regex("""\s*(</p>|</h\d>|<br\s*/?>)\s*""", RegexOption.IGNORE_CASE)
private val HtmlTag = Regex("<[^>]+>")
private val HtmlEntity = Regex("&(#\\d+|#x[0-9a-fA-F]+|amp|lt|gt|quot|apos|nbsp);")
private val SpaceRun = Regex("[ \t]+")

/** The plain text of a tafsir's HTML, with a blank line between paragraphs. */
internal fun htmlParagraphs(html: String): String =
    html.replace(ParagraphBreak, "\n")
        .replace(HtmlTag, "")
        .replace(HtmlEntity) { match ->
            when (val entity = match.groupValues[1]) {
                "amp" -> "&"
                "lt" -> "<"
                "gt" -> ">"
                "quot" -> "\""
                "apos" -> "'"
                "nbsp" -> " "
                else -> {
                    val code = if (entity.startsWith("#x")) entity.drop(2).toInt(16) else entity.drop(1).toInt()
                    String(Character.toChars(code))
                }
            }
        }
        .lines()
        .map { it.replace(SpaceRun, " ").trim() }
        .filter { it.isNotEmpty() }
        .joinToString("\n\n")
