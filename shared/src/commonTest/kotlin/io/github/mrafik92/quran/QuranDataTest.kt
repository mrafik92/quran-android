package io.github.mrafik92.quran

import kotlin.test.Test
import kotlin.test.assertEquals

class QuranDataTest {
    private val xml = """<?xml version="1.0" encoding="utf-8" ?>
<!-- A comment with <sura index="9"> in it. -->
<quran type="metadata" version="1.0">
	<suras alias="chapters">
		<sura index="1" ayas="7" start="0" name="الفاتحة" tname="Al-Faatiha" ename="The Opening" type="Meccan" />
		<sura index='6' ayas="165" name="الأنعام" tname="Al-An'aam" ename="Bread &amp; &#x645;&#1604;" type="Meccan"/>
		<sura
			index="2" ayas="286" name="البقرة" tname="Al-Baqara" />
	</suras>
	<juzs><juz index="1" sura="1" aya="1"/><juz index="2" sura="2" aya="142"/></juzs>
	<quarters><quarter index="1" sura="1" aya="1" /></quarters>
	<pages><page index="1" sura="1" aya="1" /><page index="2" sura="2" aya="1" /></pages>
</quran>
"""

    @Test
    fun surahsAndDivisionsAreReadFromTheirAttributes() {
        val metadata = parseQuranMetadata(xml)
        assertEquals(
            listOf(
                Surah(1, SurahTransliterations[0], "الفاتحة", 7, "Meccan", "Al-Faatiha"),
                Surah(6, SurahTransliterations[5], "الأنعام", 165, "Meccan", "Al-An'aam"),
                Surah(2, SurahTransliterations[1], "البقرة", 286, "", "Al-Baqara")
            ),
            metadata.surahs
        )
        assertEquals(listOf(VerseKey(1, 1), VerseKey(2, 142)), metadata.juzStarts)
        assertEquals(listOf(VerseKey(1, 1)), metadata.quarters)
        assertEquals(listOf(VerseKey(1, 1), VerseKey(2, 1)), metadata.pageStarts)
    }

    @Test
    fun entitiesInAttributesAreDecoded() {
        val tag = xmlStartTags(xml).first { it.name == "sura" && it.attribute("index") == "6" }
        assertEquals("Bread & مل", tag.attribute("ename"))
    }
}
