package io.github.mrafik92.quran

/**
 * The words a reciter is expected to say from [from] to the end of its surah, with Tanzil's spellings. Tanzil's
 * words line up one to one with the Madani page's word positions, except in 37:130, where the page writes
 * إِلْ يَاسِينَ as one word.
 */
internal fun recitationWords(quran: Quran, from: WordRef): List<ExpectedWord> {
    val verses = quran.verses.getValue(from.key.surah)
    return verses.drop(from.key.ayah - 1).flatMap { verse ->
        val words = verse.text.split(' ').filter { it.isNotEmpty() && !isStandaloneMark(it) }
        val joined = if (verse.key == VerseKey(37, 130)) words.dropLast(2) + words.takeLast(2).joinToString(" ") else words
        joined.mapIndexed { index, text -> ExpectedWord(WordRef(verse.key, index + 1), text) }
    }.dropWhile { it.ref.key == from.key && it.ref.position < from.position }
}
