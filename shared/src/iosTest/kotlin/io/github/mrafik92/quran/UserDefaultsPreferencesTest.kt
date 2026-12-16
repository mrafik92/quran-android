package io.github.mrafik92.quran

import platform.Foundation.NSUserDefaults
import kotlin.random.Random
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class UserDefaultsPreferencesTest {
    private val suite = "io.github.mrafik92.quran.test-${Random.nextLong().toULong()}"
    private val preferences = UserDefaultsPreferences(suite)

    @AfterTest
    fun cleanUp() {
        NSUserDefaults.standardUserDefaults.removePersistentDomainForName(suite)
    }

    @Test
    fun missingKeysGiveTheirDefaults() {
        assertEquals(7, preferences.int("surah", 7))
        assertEquals(1.5f, preferences.float("zoom", 1.5f))
        assertTrue(preferences.boolean("tajweed", true))
        assertNull(preferences.string("reciter"))
        assertNull(preferences.stringSet("bookmarks"))
    }

    @Test
    fun eachTypeReadsBackAsSaved() {
        preferences.edit {
            putInt("surah", 114)
            putFloat("zoom", 2.25f)
            putBoolean("tajweed", false)
            putString("reciter", "ALAFASY")
            putStringSet("bookmarks", setOf("2:255", "18:10"))
        }
        val again = UserDefaultsPreferences(suite)
        assertEquals(114, again.int("surah", 0))
        assertEquals(2.25f, again.float("zoom", 1f))
        assertFalse(again.boolean("tajweed", true))
        assertEquals("ALAFASY", again.string("reciter"))
        assertEquals(setOf("2:255", "18:10"), again.stringSet("bookmarks"))
    }

    @Test
    fun readerSettingsKeepTheReadingPositionAndBookmarks() {
        val settings = ReaderSettings(preferences)
        settings.saveReadingPosition(VerseKey(36, 1), highlight = true)
        settings.bookmarks = setOf("36:1")
        settings.recentSearches = listOf("الرحمن", "kahf")
        val again = ReaderSettings(UserDefaultsPreferences(suite))
        assertEquals(36, again.savedSurah)
        assertEquals(1, again.savedAyah)
        assertTrue(again.highlightReadingPosition(false))
        assertEquals(setOf("36:1"), again.bookmarks)
        assertEquals(listOf("الرحمن", "kahf"), again.recentSearches)
    }

    @Test
    fun foundationComposesTextLikeJavasNormalizer() {
        // A followed by a combining acute, and alef followed by a combining hamza above.
        assertEquals("Á", "Á".toNfc())
        assertEquals("أ", "أ".toNfc())
        assertEquals("ٱلْحَمْدُ", "ٱلْحَمْدُ".toNfc())
    }
}
