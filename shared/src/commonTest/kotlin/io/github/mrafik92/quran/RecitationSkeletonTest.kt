package io.github.mrafik92.quran

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/** The skeletons' lookahead, lookbehind and Unicode-class patterns, on every platform the shared module builds for. */
class RecitationSkeletonTest {
    @Test
    fun uthmaniAndStandardSpellingsShareASkeleton() {
        listOf(
            "ٱلرَّحْمَـٰنِ" to "الرَّحْمَنِ", "ٱلْعَـٰلَمِينَ" to "الْعَالَمِينَ", "ٱلصِّرَٰطَ" to "الصِّرَاطَ",
            "ٱلسَّمَـٰوَٰتِ" to "السَّمَاوَاتِ", "شَىْءٍ" to "شَيْءٍ", "لَهُۥ" to "لَهُ", "إِلَـٰهَ" to "إِلَهَ",
            "يَـُٔودُهُۥ" to "يَأُودُهُ", "إِحْدَىٰهُمَا" to "إِحْدَاهُمَا",
            "وَزَكَوٰةً" to "وَزَكَاةً", "ٱلصَّلَوٰةَ" to "الصَّلَاةَ", "ٱلْحَيَوٰةِ" to "الْحَيَاةِ", "ٱلَّيْلِ" to "اللَّيْلِ",
            "إِبْرَٰهِـۧمَ" to "إِبْرَاهِيمَ", "دَاوُۥدَ" to "دَاوُودَ", "يُحْىِۦ" to "يُحْيِي", "ٱلرُّءْيَا" to "الرُّؤْيَا",
            "بَصْۜطَةً" to "بَسْطَةً", "نُـۨجِى" to "نُنْجِي"
        ).forEach { (uthmani, standard) ->
            assertEquals(recitationSkeleton(uthmani), recitationSkeleton(standard), uthmani)
        }
    }

    @Test
    fun normalizingSpellingsKeepsDifferentWordsApart() {
        assertNotEquals(recitationSkeleton("ٱللَّهُ"), recitationSkeleton("لَهُ"))
        assertTrue('و' in recitationSkeleton("ٱلسَّمَـٰوَٰتِ"), "و of السماوات is a letter")
        assertNotEquals(recitationSkeleton("فَبِأَىِّ"), recitationSkeleton("فَبِ"))
    }

    @Test
    fun theYaAfterAHamzaThatUthmaniWritesAsAlifIsDropped() {
        // رأى in the standard spelling, رءا in Uthmani: the ى follows a hamza with a fatha, a lookbehind.
        assertEquals(recitationSkeleton("رَءَا"), recitationSkeleton("رَأَى"))
    }
}
