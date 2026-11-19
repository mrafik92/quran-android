package io.github.mrafik92.quran

import android.content.res.AssetManager
import android.util.Xml
import androidx.annotation.StringRes
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import java.io.FileNotFoundException
import java.net.HttpURLConnection
import java.net.URI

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
                        "sura" -> {
                            val number = xml.getAttributeValue(null, "index").toInt()
                            chapters += Surah(
                                number,
                                SurahTransliterations[number - 1],
                                xml.getAttributeValue(null, "name"),
                                xml.getAttributeValue(null, "ayas").toInt(),
                                xml.getAttributeValue(null, "type").orEmpty(),
                                tanzilName = xml.getAttributeValue(null, "tname")
                            )
                        }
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

enum class Edition(
    @StringRes val label: Int,
    val key: String,
    val version: String,
    @StringRes val englishCredit: Int? = null,
    val isTafseer: Boolean = false
) {
    ROWWAD(R.string.edition_rowwad, "english_rwwad", "1.0.21", R.string.translation_rowwad_attribution),
    NOOR(R.string.edition_noor, "english_saheeh", "1.1.2", R.string.translation_noor_attribution),
    MUYASSAR(R.string.edition_muyassar, "arabic_moyassar", "1.0.1", isTafseer = true),
    MUKHTASAR(R.string.edition_mukhtasar, "arabic_mokhtasar", "1.0.0", isTafseer = true),
    YASEER(R.string.edition_yaseer, "arabic_yaseer", "1.0.22", isTafseer = true),
    NAFAHAT(R.string.edition_nafahat, "arabic_nafahat", "1.0.0", isTafseer = true);

    companion object {
        val tafseers get() = entries.filter { it.isTafseer }
        val translations get() = entries.filterNot { it.isTafseer }
    }

    val source get() = "https://quranenc.com/en/browse/$key"

    fun read(surah: Surah): Map<Int, StudyNote> {
        val url = URI("https://quranenc.com/api/v1/translation/sura/$key/${surah.number}").toURL()
        val connection = url.openConnection() as HttpURLConnection
        connection.connectTimeout = 10_000
        connection.readTimeout = 10_000
        try {
            val response = connection.inputStream.bufferedReader().use { it.readText() }
            val results = JSONObject(response).getJSONArray("result")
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
        } finally {
            connection.disconnect()
        }
    }
}

data class StudyNote(val text: String, val footnotes: String)
