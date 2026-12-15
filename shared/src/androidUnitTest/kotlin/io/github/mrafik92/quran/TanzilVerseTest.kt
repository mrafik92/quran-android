package io.github.mrafik92.quran

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals

class TanzilVerseTest {
    @Test
    fun onlyStandaloneBasmalaIsRemovedFromBundledVerses() {
        val lines = File("../app/src/main/assets/quran-uthmani.txt").readLines()
            .filter { it.firstOrNull()?.isDigit() == true }
        val basmala = lines.first().substringAfterLast('|')
        val removed = mutableSetOf<Int>()

        for (line in lines) {
            val (surah, ayah, raw) = line.split('|', limit = 3)
            val key = VerseKey(surah.toInt(), ayah.toInt())
            val verse = Verse.fromTanzilLine(line)
            assertEquals(key, verse.key)
            if (key.ayah == 1 && key.surah != 1 && key.surah != 9) {
                val prefix = if (key.surah in setOf(95, 97)) "بّ" + basmala.drop(1) else basmala
                assertEquals(raw, "$prefix ${verse.text}", key.toString())
                removed += key.surah
            } else {
                assertEquals(raw, verse.text, key.toString())
            }
        }
        assertEquals(112, removed.size)
    }
}
