package io.github.mrafik92.quran

/**
 * A small store of values that survives restarts: one SharedPreferences file on Android, and on Apple platforms
 * the user defaults. Reading a key saved with another type fails, as it does in SharedPreferences.
 */
interface Preferences {
    fun int(key: String, default: Int): Int
    fun float(key: String, default: Float): Float
    fun boolean(key: String, default: Boolean): Boolean
    fun string(key: String): String?
    fun stringSet(key: String): Set<String>?

    /** Saves the values [change] puts, all together, without waiting for the disk. */
    fun edit(change: Editor.() -> Unit)

    interface Editor {
        fun putInt(key: String, value: Int)
        fun putFloat(key: String, value: Float)
        fun putBoolean(key: String, value: Boolean)
        fun putString(key: String, value: String)
        fun putStringSet(key: String, value: Set<String>)
    }
}

/**
 * The reader's settings and state, kept in the `reader` preferences under the keys and types every earlier build
 * used, so an update keeps bookmarks, the reading position and every choice.
 */
class ReaderSettings(private val preferences: Preferences) {
    /** Light or dark only. An earlier build saved "theme" as SYSTEM, LIGHT or DARK. */
    var darkTheme: Boolean
        get() = preferences.boolean("darkTheme", preferences.string("theme") == "DARK")
        set(value) = preferences.edit { putBoolean("darkTheme", value) }

    var playbackSpeed: Float
        get() = preferences.float("playbackSpeed", 1f)
        set(value) = preferences.edit { putFloat("playbackSpeed", value) }

    /** The surah last read, or 0 before anything was. */
    val savedSurah: Int get() = preferences.int("surah", 0)

    /** The ayah last read in [savedSurah]. */
    val savedAyah: Int get() = preferences.int("ayah", 1)

    /** The last reading position, and whether the reader shows it highlighted when it next opens. */
    fun saveReadingPosition(key: VerseKey, highlight: Boolean) = preferences.edit {
        putInt("surah", key.surah)
        putInt("ayah", key.ayah)
        putBoolean("highlightReadingPosition", highlight)
    }

    fun highlightReadingPosition(default: Boolean): Boolean = preferences.boolean("highlightReadingPosition", default)

    var thematicShading: Boolean
        get() = preferences.boolean("thematicShading", true)
        set(value) = preferences.edit { putBoolean("thematicShading", value) }

    var tajweed: Boolean
        get() = preferences.boolean("tajweed", true)
        set(value) = preferences.edit { putBoolean("tajweed", value) }

    var recitationDebug: Boolean
        get() = preferences.boolean("recitationDebug", false)
        set(value) = preferences.edit { putBoolean("recitationDebug", value) }

    var largeText: Boolean
        get() = preferences.boolean("largeText", false)
        set(value) = preferences.edit { putBoolean("largeText", value) }

    var zoom: Float
        get() = preferences.float("zoom", 1.5f)
        set(value) = preferences.edit { putFloat("zoom", value) }

    /** Searches that led to an opened result, newest first, saved one per line. */
    var recentSearches: List<String>
        get() = preferences.string("recentSearches").orEmpty().lines().filter { it.isNotBlank() }
        set(value) = preferences.edit { putString("recentSearches", value.joinToString("\n")) }

    /** The chosen reciter's enum name. */
    val reciter: String? get() = preferences.string("reciter")

    fun saveReciter(name: String) = preferences.edit { putString("reciter", name) }

    /** The study view's choices: the display's enum name and the editions' keys. */
    val studyDisplay: String? get() = preferences.string("studyDisplay")
    val tafseerEdition: String? get() = preferences.string("tafseerEdition")
    val translationEdition: String? get() = preferences.string("translationEdition")
    val studyTafseerBeneath: Boolean get() = preferences.boolean("studyTafseerBeneath", false)

    fun saveStudyOptions(display: String, tafseer: String, translation: String, tafseerBeneath: Boolean) =
        preferences.edit {
            putString("studyDisplay", display)
            putString("tafseerEdition", tafseer)
            putString("translationEdition", translation)
            putBoolean("studyTafseerBeneath", tafseerBeneath)
        }

    var studyTextScale: Float
        get() = preferences.float("studyTextScale", 1f)
        set(value) = preferences.edit { putFloat("studyTextScale", value) }

    /** Bookmarked ayat as `surah:ayah`. */
    var bookmarks: Set<String>
        get() = preferences.stringSet("bookmarks").orEmpty().toSet()
        set(value) = preferences.edit { putStringSet("bookmarks", value) }

    /** The one-time hints the reader has dismissed. */
    var dismissedHints: Set<String>
        get() = preferences.stringSet("dismissedHints").orEmpty().toSet()
        set(value) = preferences.edit { putStringSet("dismissedHints", value) }
}

/**
 * The download queue as the `downloads` preferences keep it: item ids in order, separated by commas, and whether
 * the queue is paused. Downloads interrupted by the app being closed continue from it.
 */
class SavedDownloadQueue(private val preferences: Preferences) {
    val ids: List<String> get() = preferences.string("queue").orEmpty().split(',')
    val paused: Boolean get() = preferences.boolean("paused", false)

    fun save(ids: List<String>, paused: Boolean) = preferences.edit {
        putString("queue", ids.joinToString(","))
        putBoolean("paused", paused)
    }
}
