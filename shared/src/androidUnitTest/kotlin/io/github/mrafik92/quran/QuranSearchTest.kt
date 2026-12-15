package io.github.mrafik92.quran

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class QuranSearchTest {
    // Unit tests run from the shared module, so the app's bundled Tanzil text is a plain file here.
    private val verses: Map<Int, List<Verse>> = File("../app/src/main/assets/quran-uthmani.txt").readLines()
        .filter { it.isNotEmpty() && it[0].isDigit() }
        .map(Verse::fromTanzilLine)
        .groupBy { it.key.surah }

    private val surahs = (1..114).map { number ->
        // Tanzil's tname spellings for the surahs the tests search by name.
        val names = mapOf(1 to ("Al-Faatiha" to "الفاتحة"), 2 to ("Al-Baqara" to "البقرة"), 112 to ("Al-Ikhlaas" to "الإخلاص"))
        val (tanzil, arabic) = names[number] ?: ("Surah $number" to "سورة")
        Surah(number, SurahTransliterations[number - 1], arabic, verses.getValue(number).size, tanzilName = tanzil)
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
    fun surahsMatchDisplayAndTanzilSpellings() {
        for (query in listOf("fatiha", "fatihah", "faatiha", "al fatihah")) {
            assertEquals(listOf(1), search.search(query).surahs.map { it.number }, query)
        }
        for (query in listOf("baqara", "baqarah")) assertEquals(listOf(2), search.search(query).surahs.map { it.number }, query)
        for (query in listOf("ikhlas", "ikhlaas")) assertEquals(listOf(112), search.search(query).surahs.map { it.number }, query)
    }

    @Test
    fun transliterationsCoverEverySurahInOneStyle() {
        assertEquals(114, SurahTransliterations.size)
        assertEquals(114, SurahTransliterations.toSet().size)
        assertEquals("Al-Fatihah", SurahTransliterations[0])
        assertEquals("Al-Baqarah", SurahTransliterations[1])
        assertEquals("Al-Ikhlas", SurahTransliterations[111])
        assertEquals("An-Nas", SurahTransliterations[113])
    }

    @Test
    fun resultsAreCappedButCounted() {
        val results = search.search("الله", limit = 50)
        assertEquals(50, results.ayat.size)
        assertTrue(results.totalAyat > 1000)
    }
}
