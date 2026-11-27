package io.github.mrafik92.quran

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class QuranComTafsirTest {
    @Test
    fun paragraphsKeepTheirTextWithoutMarkup() {
        val html = """<p><span class="arabic qpc-hafs">( الذين يؤمنون بالغيب )</span></p>""" +
            """<p lang="ar" class="ar ">قال ابن جرير ،<span class="blue"> قلت :</span> الإيمان &amp; التصديق .</p>"""
        assertEquals("( الذين يؤمنون بالغيب )\n\nقال ابن جرير ، قلت : الإيمان & التصديق .", htmlParagraphs(html))
    }

    @Test
    fun headingsStartTheirOwnParagraph() {
        assertEquals("Meaning of Nifaq\n\nNifaq means", htmlParagraphs("<h2>Meaning of Nifaq</h2><p>Nifaq means</p>"))
    }

    @Test
    fun anEmptyRowSharesTheNoteAboveIt() {
        val notes = quranComNotes(listOf(8 to "<p>a</p>", 9 to "", 10 to "<p>b</p>"))
        assertEquals(notes[8], notes[9])
        assertEquals(mapOf(8 to 8..9, 9 to 8..9), sharedNoteRanges(notes))
    }

    @Test
    fun ayatQuranComLeavesOutHaveNoNote() {
        val notes = quranComNotes(listOf(15 to "<p>a</p>", 17 to "<p>b</p>"))
        assertFalse(16 in notes)
        assertEquals(emptyMap<Int, IntRange>(), sharedNoteRanges(notes))
    }

    @Test
    fun anEmptyFirstRowHasNoNote() {
        assertEquals(setOf(2), quranComNotes(listOf(1 to "", 2 to "<p>b</p>")).keys)
    }
}
