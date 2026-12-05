package io.github.mrafik92.quran

/**
 * Finds surahs by number, English or Arabic name, and ayat by words in the Uthmani text.
 *
 * Arabic is compared without harakat, Quranic annotation marks or tatweel, with alef and alef maqsura
 * forms folded, so plain typing like "الرحمن" finds "ٱلرَّحْمَٰنِ". An alef typed inside a word is optional,
 * because Uthmani often writes it as a dagger alef or leaves it out: "الكتاب" finds "ٱلْكِتَـٰبُ".
 * Other Uthmani spellings, such as "ٱلصَّلَوٰةَ" for "الصلاة", still need the Uthmani letters.
 */
internal class QuranSearch(private val surahs: List<Surah>, verseMap: Map<Int, List<Verse>>) {
    private val verses = (1..surahs.size).flatMap { verseMap.getValue(it) }
    private val plain = verses.map { normalizeArabic(it.text) }
    // Both the display name and Tanzil's spelling match, so "fatiha", "fatihah" and "faatiha" all work.
    private val surahNames = surahs.map { setOf(latinKey(it.name), latinKey(it.tanzilName)) to normalizeArabic(it.arabic) }

    class Results(val surahs: List<Surah>, val ayat: List<Verse>, val totalAyat: Int)

    fun search(query: String, limit: Int = 200): Results {
        val text = query.trim()
        if (text.isEmpty()) return Results(emptyList(), emptyList(), 0)
        val arabic = normalizeArabic(text)
        val latin = latinKey(text)
        val number = text.toIntOrNull()
        val surahMatches = surahs.filterIndexed { index, surah ->
            val (english, arabicName) = surahNames[index]
            surah.number == number ||
                (latin.isNotEmpty() && english.any { it.contains(latin) }) ||
                (arabic.isNotBlank() && alefOptional(arabic).containsMatchIn(arabicName))
        }
        if (arabic.length < 2 || arabic.none { it in 'ء'..'ي' }) return Results(surahMatches, emptyList(), 0)
        val pattern = alefOptional(arabic)
        val matches = verses.indices.filter { pattern.containsMatchIn(plain[it]) }
        return Results(surahMatches, matches.take(limit).map(verses::get), matches.size)
    }
}

/** Makes each alef after the first letter of a word optional. */
private fun alefOptional(query: String) = Regex(buildString {
    query.forEachIndexed { index, c ->
        if (c == 'ا' && index > 0 && query[index - 1] != ' ') append("ا?") else append(Regex.escape(c.toString()))
    }
})

/** Drops harakat, Quranic marks, tatweel and the dagger alef, and folds alef forms and alef maqsura. */
internal fun normalizeArabic(text: String): String {
    val out = StringBuilder(text.length)
    for (c in text) {
        when (c) {
            in 'ً'..'ٟ', 'ـ', 'ٰ', in 'ۖ'..'ۭ' -> Unit
            'ٱ', 'أ', 'إ', 'آ' -> out.append('ا')
            'ى' -> out.append('ي')
            else -> out.append(if (c.isWhitespace()) ' ' else c)
        }
    }
    return out.toString().replace(Regex(" +"), " ").trim()
}

/** Letters only, lowercase, so "Al-Baqara" is found by "baqara" or "al baqara". */
internal fun latinKey(text: String) = text.lowercase().filter { it in 'a'..'z' }

/** How many recent searches are kept. */
internal const val RecentSearchLimit = 10

/**
 * Puts [query] first in [history], newest first. A query that differs from an older one only in harakat,
 * spacing or letter case replaces it, and the oldest searches drop off past [limit].
 */
internal fun addRecentSearch(history: List<String>, query: String, limit: Int = RecentSearchLimit): List<String> {
    val text = query.trim().replace(Regex("\\s+"), " ")
    if (text.isEmpty()) return history
    val key = recentSearchKey(text)
    return (listOf(text) + history.filter { recentSearchKey(it) != key }).take(limit)
}

private fun recentSearchKey(text: String) = normalizeArabic(text).lowercase()
