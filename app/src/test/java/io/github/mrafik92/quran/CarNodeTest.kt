package io.github.mrafik92.quran

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CarNodeTest {
    @Test
    fun idsParseBackToTheirNodes() {
        val nodes = listOf(
            CarNode.Root,
            CarNode.Continue,
            CarNode.SurahNode(2),
            CarNode.AyahNode(VerseKey(2, 255)),
            CarNode.Play(VerseKey(114, 6), Reciter.QATAMI)
        )
        nodes.forEach { assertEquals(it, CarNode.parse(it.id)) }
    }

    @Test
    fun unknownIdsAreRejected() {
        listOf("", "2:255", "surah", "surah/x", "ayah/2", "play/2/255", "play/2/255/NOBODY", "root/1", "surah/2/3")
            .forEach { assertNull(it, CarNode.parse(it)) }
    }

    @Test
    fun surahsStartAtTheLastSurahAndWrap() {
        assertEquals((1..114).toList(), CarNode.surahOrder(1))
        assertEquals(listOf(113, 114) + (1..112), CarNode.surahOrder(113))
    }

    @Test
    fun ayatStartAtTheLastAyahAndWrap() {
        assertEquals(listOf(5, 6, 7, 1, 2, 3, 4), CarNode.ayahOrder(7, 5))
        assertEquals((1..7).toList(), CarNode.ayahOrder(7, 1))
    }

    @Test
    fun lastReciterComesFirst() {
        val order = CarNode.reciterOrder(Reciter.MINSHAWI)
        assertEquals(Reciter.MINSHAWI, order.first())
        assertEquals(Reciter.entries.toSet(), order.toSet())
        assertEquals(Reciter.entries.size, order.size)
    }

    private val surahs = listOf(
        Surah(1, "Al-Fatihah", "الفاتحة", 7, tanzilName = "Al-Faatiha"),
        Surah(18, "Al-Kahf", "الكهف", 110),
        Surah(50, "Qaf", "ق", 45),
        Surah(110, "An-Nasr", "النصر", 3),
        Surah(113, "Al-Falaq", "الفلق", 5),
        Surah(114, "An-Nas", "الناس", 6)
    ).let { known -> (1..114).map { n -> known.firstOrNull { it.number == n } ?: Surah(n, "Surah$n", "س$n", 1) } }

    @Test
    fun voiceRequestsFindTheNamedSurah() {
        assertEquals(18, CarNode.voiceSurah("سورة الكهف", surahs)?.number)
        assertEquals(18, CarNode.voiceSurah("سُورَةُ الْكَهْفِ", surahs)?.number)
        assertEquals(18, CarNode.voiceSurah("surat al kahf", surahs)?.number)
        assertEquals(18, CarNode.voiceSurah("Kahf", surahs)?.number)
        assertEquals(18, CarNode.voiceSurah("surah 18", surahs)?.number)
        assertEquals(1, CarNode.voiceSurah("al faatiha", surahs)?.number)
        assertEquals(113, CarNode.voiceSurah("سورة الفلق", surahs)?.number)
        assertEquals(50, CarNode.voiceSurah("سورة ق", surahs)?.number)
        assertEquals(114, CarNode.voiceSurah("an nas", surahs)?.number)
        assertEquals(110, CarNode.voiceSurah("an nasr", surahs)?.number)
    }

    @Test
    fun voiceRequestsWithoutASurahResume() {
        assertNull(CarNode.voiceSurah("", surahs))
        assertNull(CarNode.voiceSurah("Quran", surahs))
        assertNull(CarNode.voiceSurah("surah 200", surahs))
    }
}
