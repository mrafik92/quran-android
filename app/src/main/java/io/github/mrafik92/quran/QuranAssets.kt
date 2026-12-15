package io.github.mrafik92.quran

import android.content.res.AssetManager
import android.util.Xml
import org.xmlpull.v1.XmlPullParser
import java.io.FileNotFoundException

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

/** Reads the Quran from the bundled Tanzil files and the local Madani layout, when it is present. */
fun Quran.Companion.load(assets: AssetManager): Quran {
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
    val madaniPageStarts = try {
        assets.open("madani-local/page-starts.txt").bufferedReader().useLines { Quran.pageStarts(it) }
    } catch (_: FileNotFoundException) {
        null
    }
    return assets.open("quran-uthmani.txt").bufferedReader().useLines { lines ->
        Quran.assemble(
            chapters, juzStarts, pageStarts, quarters, lines, madaniPageStarts,
            readPassageShading(assets), MadaniPage.hasTajweed(assets)
        )
    }
}
