package io.github.mrafik92.quran

import kotlin.test.Test
import kotlin.test.assertEquals

class MadaniLinesTest {
    @Test
    fun readsWordsHeadingsAndBasmalas() {
        val lines = madaniLines(
            """
            {"page": 2, "lines": [
              {"line": 1, "type": "surah_name", "decor": {"surah": 2}},
              {"line": 2, "type": "basmallah"},
              {"line": 3, "type": "text", "centered": true, "words": [
                {"location": "2:1:1", "qpcV2": "ﱁ", "kind": "word"},
                {"location": "2:1:2", "qpcV2": "ﱂ", "kind": "marker"}
              ]},
              {"line": 4, "type": "text", "words": [{"location": "2:2:1", "qpcV2": "ﱃ"}]},
              {"line": 5, "type": "ornament"}
            ]}
            """
        )

        assertEquals(
            listOf(
                MadaniLine.Heading(2),
                MadaniLine.Basmala,
                MadaniLine.Text(
                    listOf(MadaniWord(VerseKey(2, 1), 1, "ﱁ", marker = false), MadaniWord(VerseKey(2, 1), 2, "ﱂ", marker = true)),
                    centered = true
                ),
                MadaniLine.Text(listOf(MadaniWord(VerseKey(2, 2), 1, "ﱃ", marker = false)), centered = false)
            ),
            lines
        )
    }
}
