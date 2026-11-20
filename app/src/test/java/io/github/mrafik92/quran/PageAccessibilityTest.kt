package io.github.mrafik92.quran

import androidx.compose.ui.geometry.Rect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PageAccessibilityTest {
    private val first = VerseKey(2, 283)
    private val second = VerseKey(2, 284)
    private val third = VerseKey(2, 285)

    @Test
    fun eachAyahIsOneNodeOverTheLinesItHasToItself() {
        // Right to left: 2:283 ends on the second line, where 2:284 starts and runs onto the third.
        val bands = listOf(
            SelectionArea(first, Rect(0f, 0f, 100f, 10f)),
            SelectionArea(first, Rect(60f, 10f, 100f, 20f)),
            SelectionArea(second, Rect(0f, 10f, 60f, 20f)),
            SelectionArea(second, Rect(0f, 20f, 100f, 30f)),
            SelectionArea(third, Rect(0f, 40f, 100f, 50f))
        )
        val heading = PageReadingNode.Heading(3, Rect(0f, 30f, 100f, 40f))

        assertEquals(
            listOf(
                PageReadingNode.Ayah(first, Rect(0f, 0f, 100f, 10f)),
                PageReadingNode.Ayah(second, Rect(0f, 20f, 100f, 30f)),
                heading,
                PageReadingNode.Ayah(third, Rect(0f, 40f, 100f, 50f))
            ),
            pageReadingNodes(bands, listOf(heading))
        )
    }

    @Test
    fun ayatSharingEveryLineTakeTheirWidestBandWithoutOverlapping() {
        // Page 50: 3:1 and 3:2 share the first line with the start of 3:3, which ends sharing a line with 3:4.
        val one = VerseKey(3, 1)
        val two = VerseKey(3, 2)
        val three = VerseKey(3, 3)
        val four = VerseKey(3, 4)
        val bands = listOf(
            SelectionArea(one, Rect(90f, 0f, 100f, 10f)),
            SelectionArea(two, Rect(40f, 0f, 90f, 10f)),
            SelectionArea(three, Rect(0f, 0f, 40f, 10f)),
            SelectionArea(three, Rect(20f, 10f, 100f, 20f)),
            SelectionArea(four, Rect(0f, 10f, 20f, 20f)),
            SelectionArea(four, Rect(0f, 20f, 100f, 30f))
        )

        val nodes = pageReadingNodes(bands, emptyList())

        assertEquals(listOf(one, two, three, four), nodes.map { (it as PageReadingNode.Ayah).key })
        assertEquals(Rect(20f, 10f, 100f, 20f), nodes[2].bounds)
        for ((index, node) in nodes.withIndex()) {
            for (other in nodes.drop(index + 1)) {
                val overlap = node.bounds.intersect(other.bounds)
                assertTrue("${node} overlaps ${other}", overlap.width <= 0f || overlap.height <= 0f)
            }
        }
    }

    @Test
    fun wordSpellingsSkipStandalonePauseMarks() {
        val text = "وَإِن كُنتُمْ عَلَىٰ سَفَرٍ ۖ فَإِنْ"
        assertEquals(listOf("وَإِن", "كُنتُمْ", "عَلَىٰ", "سَفَرٍ", "فَإِنْ"), ayahWordSpellings(text, 5))
    }

    @Test
    fun wordSpellingsAreWithheldWhenCountsDiffer() {
        // Tanzil writes 37:130's إل ياسين as two words, where the Madani page has one.
        assertNull(ayahWordSpellings("سَلَـٰمٌ عَلَىٰٓ إِلْ يَاسِينَ", 3))
    }
}
