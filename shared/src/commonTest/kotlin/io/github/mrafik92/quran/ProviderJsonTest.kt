package io.github.mrafik92.quran

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails

class ProviderJsonTest {
    private val kawthar = Surah(108, "Al-Kawthar", "الكوثر", 3)

    private fun quranEncRow(sura: String, aya: String, footnotes: String) = aya.trim('"').let {
        """{"id":"$it","sura":$sura,"aya":$aya,"arabic_text":"\u0628","translation":"Text $it","footnotes":$footnotes}"""
    }

    @Test
    fun quranEncNumbersMayBeStringsAndFootnotesNull() {
        val json = """{"result":[${quranEncRow("\"108\"", "\"1\"", "\"[1] A river.\"")},""" +
            "${quranEncRow("108", "2", "null")},${quranEncRow("\"108\"", "3", "\"\"")}]}"
        assertEquals(
            mapOf(1 to StudyNote("Text 1", "[1] A river."), 2 to StudyNote("Text 2", ""), 3 to StudyNote("Text 3", "")),
            quranEncNotes(json, kawthar)
        )
    }

    @Test
    fun aQuranEncSurahMissingAnAyahOrFromAnotherSurahFails() {
        assertFails { quranEncNotes("""{"result":[${quranEncRow("108", "1", "\"\"")}]}""", kawthar) }
        val other = (1..3).joinToString(",") { quranEncRow("107", "$it", "\"\"") }
        assertFails { quranEncNotes("""{"result":[$other]}""", kawthar) }
        assertFails { quranEncNotes("""{"error":"not found"}""", kawthar) }
    }

    @Test
    fun quranComRowsBecomeParagraphsAndShareNotes() {
        val json = """{"tafsirs":[""" +
            """{"id":1,"resource_id":14,"verse_key":"108:1","language_id":9,"text":"<p>a <span class=\"blue\">b</span></p><p>c</p>"},""" +
            """{"id":2,"resource_id":14,"verse_key":"108:2","language_id":9,"text":""}""" +
            """],"pagination":{"per_page":3,"current_page":1,"next_page":null,"total_pages":1,"total_records":2}}"""
        val notes = quranComTafsirNotes(json, kawthar)
        assertEquals(StudyNote("a b\n\nc", ""), notes[1])
        assertEquals(notes[1], notes[2])
        assertEquals(setOf(1, 2), notes.keys)
    }

    @Test
    fun aQuranComSurahOnSeveralPagesOrWithAStrayAyahFails() {
        val row = """{"verse_key":"108:1","text":"<p>a</p>"}"""
        assertFails { quranComTafsirNotes("""{"tafsirs":[$row],"pagination":{"total_pages":2}}""", kawthar) }
        val stray = """{"verse_key":"108:4","text":"<p>a</p>"}"""
        assertFails { quranComTafsirNotes("""{"tafsirs":[$stray],"pagination":{"total_pages":1}}""", kawthar) }
    }

    @Test
    fun theEditionRecordTakesQuranEncsVersionAndUpdate() {
        val list = """{"translations":[""" +
            """{"key":"english_saheeh","version":"1.1.2","last_update":1750772247,"pdf_url":null},""" +
            """{"key":"english_rwwad","version":"1.0.22","last_update":"1796818402"},""" +
            """{"key":"english_hilali","version":"2.0.0","last_update":0}]}"""
        assertEquals(
            EditionRecord("QuranEnc", "1.0.22", 1_796_818_402L, 5L),
            quranEncEditionRecord(list, "english_rwwad", "QuranEnc", "1.0.21", 5L)
        )
        assertEquals(
            EditionRecord("QuranEnc", "1.1.2", 1_750_772_247L, 5L),
            quranEncEditionRecord(list, "english_saheeh", "QuranEnc", "1.1.0", 5L)
        )
        // No update time, and an edition the list leaves out records the version the app credits.
        assertEquals(EditionRecord("QuranEnc", "2.0.0", null, 5L), quranEncEditionRecord(list, "english_hilali", "QuranEnc", "", 5L))
        assertEquals(EditionRecord("QuranEnc", "1.0.1", null, 5L), quranEncEditionRecord(list, "arabic_moyassar", "QuranEnc", "1.0.1", 5L))
    }

    @Test
    fun quranComWordsLeaveOutTheAyahEndMark() {
        val json = """{"verse":{"id":1,"verse_key":"1:1","words":[""" +
            """{"position":1,"char_type_name":"word","code_v2":"ﱁ","text_uthmani":"بِسْمِ"},""" +
            """{"position":2,"char_type_name":"word","code_v2":"ﱂ","text_uthmani":"ٱللَّهِ"},""" +
            """{"position":5,"char_type_name":"end","code_v2":"ﱅ","text_uthmani":"١"}]}}"""
        assertEquals(
            listOf(QuranComWord(1, "ﱁ", "بِسْمِ"), QuranComWord(2, "ﱂ", "ٱللَّهِ")),
            quranComVerseWords(json, VerseKey(1, 1))
        )
        assertFails { quranComVerseWords(json, VerseKey(1, 2)) }
    }

    @Test
    fun quranpediaEntriesKeepTheirBookAndAMissingMeaning() {
        val json = """[{"book_info":{"id":491,"name":"السراج","inspector":null},"words":[""" +
            """{"text":"بِسْمِ","meaning":"أبتدئ"},{"text":"ٱللَّهِ","meaning":null},{"text":"ٱلرَّحِيمِ"}]}]"""
        assertEquals(
            listOf(
                GlossaryEntry("السراج", "بِسْمِ", "أبتدئ"),
                // org.json read a null meaning as "null", which the word card skips.
                GlossaryEntry("السراج", "ٱللَّهِ", "null"),
                GlossaryEntry("السراج", "ٱلرَّحِيمِ", "")
            ),
            quranpediaGlossary(json)
        )
    }
}
