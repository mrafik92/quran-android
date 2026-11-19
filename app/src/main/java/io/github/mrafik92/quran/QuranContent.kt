package io.github.mrafik92.quran

import android.content.res.AssetManager
import android.util.Xml
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import java.net.HttpURLConnection
import java.net.URI

data class VerseKey(val surah: Int, val ayah: Int) {
    override fun toString() = "$surah:$ayah"
}

data class Verse(val key: VerseKey, val text: String)
data class Surah(val number: Int, val name: String, val arabic: String, val count: Int)
data class Quran(val surahs: List<Surah>, val juzStarts: List<VerseKey>, val verses: Map<Int, List<Verse>>) {
    companion object {
        fun load(assets: AssetManager): Quran {
            val chapters = mutableListOf<Surah>()
            val juzStarts = mutableListOf<VerseKey>()
            assets.open("quran-data.xml").use { input ->
                val xml = Xml.newPullParser()
                xml.setInput(input, "UTF-8")
                while (xml.next() != XmlPullParser.END_DOCUMENT) {
                    if (xml.eventType != XmlPullParser.START_TAG) continue
                    when (xml.name) {
                        "sura" -> chapters += Surah(
                            xml.getAttributeValue(null, "index").toInt(),
                            xml.getAttributeValue(null, "tname"),
                            xml.getAttributeValue(null, "name"),
                            xml.getAttributeValue(null, "ayas").toInt()
                        )
                        "juz" -> juzStarts += VerseKey(
                            xml.getAttributeValue(null, "sura").toInt(),
                            xml.getAttributeValue(null, "aya").toInt()
                        )
                    }
                }
            }
            val verses = assets.open("quran-uthmani.txt").bufferedReader().useLines { lines ->
                lines.filter { it.firstOrNull()?.isDigit() == true }.map { line ->
                    val (surah, ayah, text) = line.split('|', limit = 3)
                    Verse(VerseKey(surah.toInt(), ayah.toInt()), text)
                }.groupBy { it.key.surah }
            }
            check(chapters.size == 114 && juzStarts.size == 30)
            check(chapters.all { surah ->
                verses[surah.number]?.map { it.key.ayah } == (1..surah.count).toList()
            })
            return Quran(chapters, juzStarts, verses)
        }
    }
}

enum class Edition(val label: String, val key: String, val version: String) {
    ROWWAD("Rowwad Translation Center", "english_rwwad", "1.0.21"),
    NOOR("Noor International Center", "english_saheeh", "1.1.2"),
    MUYASSAR("At-Tafsir Al-Muyassar", "arabic_moyassar", "1.0.0");

    val attribution get() = "$label · QuranEnc · v$version"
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
