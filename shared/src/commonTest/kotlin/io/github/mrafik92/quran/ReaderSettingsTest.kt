package io.github.mrafik92.quran

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Preferences in memory, typed as SharedPreferences types them: reading a key under another type fails. */
private class MemoryPreferences(val values: MutableMap<String, Any> = mutableMapOf()) : Preferences {
    private inline fun <reified T> read(key: String): T? = values[key]?.let { it as T }
    override fun int(key: String, default: Int) = read<Int>(key) ?: default
    override fun float(key: String, default: Float) = read<Float>(key) ?: default
    override fun boolean(key: String, default: Boolean) = read<Boolean>(key) ?: default
    override fun string(key: String) = read<String>(key)
    override fun stringSet(key: String) = read<Set<String>>(key)
    override fun edit(change: Preferences.Editor.() -> Unit) {
        object : Preferences.Editor {
            override fun putInt(key: String, value: Int) { values[key] = value }
            override fun putFloat(key: String, value: Float) { values[key] = value }
            override fun putBoolean(key: String, value: Boolean) { values[key] = value }
            override fun putString(key: String, value: String) { values[key] = value }
            override fun putStringSet(key: String, value: Set<String>) { values[key] = value }
        }.change()
    }
}

class ReaderSettingsTest {
    @Test
    fun anEarlierBuildsValuesReadBackUnderTheirKeysAndTypes() {
        // What a build before the shared module saved in its "reader" preferences.
        val preferences = MemoryPreferences(mutableMapOf(
            "theme" to "DARK", "playbackSpeed" to 1.25f, "surah" to 2, "ayah" to 255,
            "highlightReadingPosition" to true, "thematicShading" to false, "tajweed" to false,
            "recitationDebug" to true, "largeText" to true, "zoom" to 2f, "recentSearches" to "الكرسي\n\nnoor",
            "reciter" to "HUSARY", "studyDisplay" to "Translation", "tafseerEdition" to "ar-tafsir-ibn-kathir",
            "translationEdition" to "english_saheeh", "studyTafseerBeneath" to true, "studyTextScale" to 1.4f,
            "bookmarks" to setOf("2:255", "18:10"), "dismissedHints" to setOf("WordMeaning")
        ))
        val settings = ReaderSettings(preferences)
        assertTrue(settings.darkTheme)
        assertEquals(1.25f, settings.playbackSpeed)
        assertEquals(2, settings.savedSurah)
        assertEquals(255, settings.savedAyah)
        assertTrue(settings.highlightReadingPosition(false))
        assertFalse(settings.thematicShading)
        assertFalse(settings.tajweed)
        assertTrue(settings.recitationDebug)
        assertTrue(settings.largeText)
        assertEquals(2f, settings.zoom)
        assertEquals(listOf("الكرسي", "noor"), settings.recentSearches)
        assertEquals("HUSARY", settings.reciter)
        assertEquals("Translation", settings.studyDisplay)
        assertEquals("ar-tafsir-ibn-kathir", settings.tafseerEdition)
        assertEquals("english_saheeh", settings.translationEdition)
        assertTrue(settings.studyTafseerBeneath)
        assertEquals(1.4f, settings.studyTextScale)
        assertEquals(setOf("2:255", "18:10"), settings.bookmarks)
        assertEquals(setOf("WordMeaning"), settings.dismissedHints)
    }

    @Test
    fun aFreshInstallHasTheDefaults() {
        val settings = ReaderSettings(MemoryPreferences())
        assertFalse(settings.darkTheme)
        assertEquals(1f, settings.playbackSpeed)
        assertEquals(0, settings.savedSurah)
        assertEquals(1, settings.savedAyah)
        assertTrue(settings.highlightReadingPosition(true))
        assertTrue(settings.thematicShading)
        assertTrue(settings.tajweed)
        assertFalse(settings.recitationDebug)
        assertFalse(settings.largeText)
        assertEquals(1.5f, settings.zoom)
        assertEquals(emptyList(), settings.recentSearches)
        assertNull(settings.reciter)
        assertNull(settings.studyDisplay)
        assertFalse(settings.studyTafseerBeneath)
        assertEquals(1f, settings.studyTextScale)
        assertEquals(emptySet(), settings.bookmarks)
    }

    @Test
    fun valuesAreSavedUnderTheKeysAndTypesEarlierBuildsRead() {
        val preferences = MemoryPreferences()
        val settings = ReaderSettings(preferences)
        settings.darkTheme = true
        settings.playbackSpeed = 0.75f
        settings.saveReadingPosition(VerseKey(36, 12), highlight = false)
        settings.thematicShading = false
        settings.tajweed = true
        settings.recitationDebug = false
        settings.largeText = true
        settings.zoom = 1.75f
        settings.recentSearches = listOf("a", "b")
        settings.saveReciter("QATAMI")
        settings.saveStudyOptions("Tafseer", "arabic_moyassar", "english_rwwad", tafseerBeneath = false)
        settings.studyTextScale = 1.2f
        settings.bookmarks = setOf("1:1")
        settings.dismissedHints = setOf("WordMeaning")
        assertEquals(
            mapOf<String, Any>(
                "darkTheme" to true, "playbackSpeed" to 0.75f, "surah" to 36, "ayah" to 12,
                "highlightReadingPosition" to false, "thematicShading" to false, "tajweed" to true,
                "recitationDebug" to false, "largeText" to true, "zoom" to 1.75f, "recentSearches" to "a\nb",
                "reciter" to "QATAMI", "studyDisplay" to "Tafseer", "tafseerEdition" to "arabic_moyassar",
                "translationEdition" to "english_rwwad", "studyTafseerBeneath" to false, "studyTextScale" to 1.2f,
                "bookmarks" to setOf("1:1"), "dismissedHints" to setOf("WordMeaning")
            ),
            preferences.values
        )
    }

    @Test
    fun theDownloadQueueKeepsItsCommaSeparatedIds() {
        val preferences = MemoryPreferences(mutableMapOf("queue" to "reciter:ALAFASY,edition:IBN_KATHIR", "paused" to true))
        val queue = SavedDownloadQueue(preferences)
        assertEquals(listOf("reciter:ALAFASY", "edition:IBN_KATHIR"), queue.ids)
        assertTrue(queue.paused)
        queue.save(listOf("edition:NOOR"), paused = false)
        assertEquals(mapOf<String, Any>("queue" to "edition:NOOR", "paused" to false), preferences.values)
        assertEquals(listOf(""), SavedDownloadQueue(MemoryPreferences()).ids)
    }
}
