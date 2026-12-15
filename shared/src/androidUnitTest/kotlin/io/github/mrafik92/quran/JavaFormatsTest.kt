package io.github.mrafik92.quran

import kotlin.test.Test
import kotlin.test.assertEquals

/** The common readers against the Java classes that wrote and read these files before. */
class JavaFormatsTest {
    @Test
    fun normalizationComposesAsJavaDoes() {
        val decomposed = "é آ ؤ"
        assertEquals(java.text.Normalizer.normalize(decomposed, java.text.Normalizer.Form.NFC), decomposed.toNfc())
        assertEquals("é آ ؤ", decomposed.toNfc())
    }
}
