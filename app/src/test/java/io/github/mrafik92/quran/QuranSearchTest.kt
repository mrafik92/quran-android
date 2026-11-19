package io.github.mrafik92.quran

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class QuranSearchTest {
    // Unit tests run from the app module, so the bundled Tanzil text is a plain file here.
    private val verses: Map<Int, List<Verse>> = File("src/main/assets/quran-uthmani.txt").readLines()
        .filter { it.isNotEmpty() && it[0].isDigit() }
        .map(Verse::fromTanzilLine)
        .groupBy { it.key.surah }

    private val surahs = (1..114).map { number ->
        val names = mapOf(1 to ("Al-Faatiha" to "الفاتحة"), 2 to ("Al-Baqara" to "البقرة"), 112 to ("Al-Ikhlaas" to "الإخلاص"))
        val (english, arabic) = names[number] ?: ("Surah $number" to "سورة")
        Surah(number, english, arabic, verses.getValue(number).size)
    }

    private val search = QuranSearch(surahs, verses)

    @Test
    fun plainArabicFindsUthmaniText() {
        val results = search.search("الرحمن الرحيم")
        assertTrue(VerseKey(1, 1) in results.ayat.map { it.key })
        assertTrue(VerseKey(1, 3) in results.ayat.map { it.key })
    }

    @Test
    fun basmalaSearchFindsOnlyAyatContainingThePhrase() {
        val results = search.search("بسم الله الرحمن الرحيم")
        assertEquals(listOf(VerseKey(1, 1), VerseKey(27, 30)), results.ayat.map { it.key })
    }

    @Test
    fun daggerAlefMatchesWithOrWithoutAlef() {
        val without = search.search("ذلك الكتاب").ayat.map { it.key }
        assertEquals(listOf(VerseKey(2, 2)), without)
        assertTrue(VerseKey(1, 2) in search.search("العالمين").ayat.map { it.key })
    }

    @Test
    fun hamzaFormsAreFolded() {
        // "قُلْ هُوَ ٱللَّهُ أَحَدٌ" typed with a bare alef.
        assertTrue(VerseKey(112, 1) in search.search("قل هو الله احد").ayat.map { it.key })
    }

    @Test
    fun surahsMatchByEnglishArabicAndNumber() {
        assertEquals(listOf(2), search.search("baqara").surahs.map { it.number })
        assertEquals(listOf(2), search.search("البقرة").surahs.map { it.number })
        assertEquals(listOf(112), search.search("الاخلاص").surahs.map { it.number })
        assertEquals(listOf(2), search.search("2").surahs.map { it.number })
    }

    @Test
    fun resultsAreCappedButCounted() {
        val results = search.search("الله", limit = 50)
        assertEquals(50, results.ayat.size)
        assertTrue(results.totalAyat > 1000)
    }
}
