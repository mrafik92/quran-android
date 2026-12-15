package io.github.mrafik92.quran

import kotlin.test.Test
import kotlin.test.assertEquals

class PropertiesTest {
    @Test
    fun valuesRoundTripWithEscapes() {
        val values = linkedMapOf(
            "provider" to "QuranEnc",
            "version" to " 1.0:2=#!\\",
            "key with space" to "تفسير\tline\nnext",
            "empty" to ""
        )
        assertEquals(values, decodeProperties(encodeProperties(values)))
    }

    @Test
    fun javasLayoutIsRead() {
        val text = "#Tue Dec 15 09:00:00 GMT 2026\n! another comment\n\n  provider = QuranCom\nversion:\n" +
            "long=first \\\n    second\nescaped=\\u0627\\u0628\nspaced value\r\nlast=x"
        assertEquals(
            mapOf(
                "provider" to "QuranCom", "version" to "", "long" to "first second", "escaped" to "اب",
                "spaced" to "value", "last" to "x"
            ),
            decodeProperties(text.encodeToByteArray())
        )
    }
}
