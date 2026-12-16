package io.github.mrafik92.quran

/** A glossary's explanation of a word, or of the [phrase] it starts or belongs to, from [book]. */
data class ArabicGloss(val text: String, val book: String, val phrase: String?)

/** A long-pressed word's Uthmani spelling, [arabic], and the closest glossary explanation, if any covers it. */
data class WordMeaning(val arabic: String, val gloss: ArabicGloss?)

private val ArabicReadingMarks = Regex("[\\p{M}ـۥۦ]")

private fun String.wordSpelling() = toNfc()
    .replace(ArabicReadingMarks, "")
    .replace('ٱ', 'ا')
    .trim()

private val WordSeparators = Regex("[\\s\\p{Z}]+")

/** Returns how many words an entry explains if it uniquely covers the selected occurrence. */
fun glossaryMatchLength(verseWords: List<String>, selected: Int, entry: String): Int? {
    val phrase = entry.split(WordSeparators).map { it.wordSpelling() }.filter { it.isNotEmpty() }
    if (phrase.isEmpty()) return null
    val starts = (0..verseWords.size - phrase.size).filter { start ->
        phrase.indices.all { offset -> verseWords[start + offset].wordSpelling() == phrase[offset] }
    }
    val start = starts.singleOrNull() ?: return null
    return phrase.size.takeIf { selected in start until start + phrase.size }
}

/**
 * Looks up [word]: Quran.com confirms the page's glyphs are the word at that position and gives its spelling, then
 * Quranpedia's glossaries for the ayah give the shortest explanation that matches one place and covers the word.
 */
suspend fun loadWordMeaning(word: MadaniWord): WordMeaning {
    val words = quranComVerseWords(
        fetchText(
            "https://api.quran.com/api/v4/verses/by_key/${word.key}?words=true&word_fields=text_uthmani,code_v2",
            WordTimeoutMillis
        ),
        word.key
    )
    val selected = words.indexOfFirst { it.position == word.position }
    val entry = words[selected]
    // The provider can separate a pause glyph from its word with a space.
    check(entry.glyphs.filterNot(Char::isWhitespace) == word.glyphs.filterNot(Char::isWhitespace))
    val spellings = words.map { it.spelling }
    val glossary = quranpediaGlossary(
        fetchText("https://api.quranpedia.net/v1/ayah/${word.key.surah}/${word.key.ayah}/meanings", WordTimeoutMillis)
    )
    val candidates = glossary.mapNotNull { definition ->
        val length = glossaryMatchLength(spellings, selected, definition.text) ?: return@mapNotNull null
        val meaning = definition.meaning
        if (meaning.isNotBlank() && meaning != "null") {
            length to ArabicGloss(meaning, definition.book, definition.text.takeIf { length > 1 })
        } else {
            null
        }
    }
    return WordMeaning(spellings[selected], candidates.minByOrNull { it.first }?.second)
}
