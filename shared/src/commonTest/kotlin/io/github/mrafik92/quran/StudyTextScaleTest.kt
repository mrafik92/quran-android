package io.github.mrafik92.quran

import kotlin.test.Test
import kotlin.test.assertEquals

class StudyTextScaleTest {
    private val options = StudyOptions(StudyDisplay.Tafseer, Edition.MUYASSAR, Edition.ROWWAD)

    @Test
    fun zoomingMultipliesTheTextScale() {
        assertEquals(1.5f, options.zoomed(1.5f).textScale, absoluteTolerance = 0.0001f)
        assertEquals(1.5f * 0.6f, options.zoomed(1.5f).zoomed(0.6f).textScale, absoluteTolerance = 0.0001f)
    }

    @Test
    fun zoomingStopsAtTheLimits() {
        assertEquals(MaxStudyTextScale, options.zoomed(10f).textScale, absoluteTolerance = 0.0001f)
        assertEquals(MinStudyTextScale, options.zoomed(0.1f).textScale, absoluteTolerance = 0.0001f)
    }

    @Test
    fun choosingAnEditionKeepsTheTextScale() {
        assertEquals(1.3f, options.zoomed(1.3f).beneath(Edition.MUYASSAR).textScale, absoluteTolerance = 0.0001f)
    }
}
