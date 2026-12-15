package io.github.mrafik92.quran

private val verseOrder = compareBy(VerseKey::surah, VerseKey::ayah)

/** The juz each surah starts in, by surah number from 1, for juz that start at [juzStarts]. */
fun surahStartJuz(surahCount: Int, juzStarts: List<VerseKey>): List<Int> =
    (1..surahCount).map { surah -> juzStarts.indexOfLast { verseOrder.compare(it, VerseKey(surah, 1)) <= 0 } + 1 }

/** The surahs that start in the juz of [juz], which covers more than one juz where the first have no surah start. */
data class JuzGroup(val juz: IntRange, val surahs: List<Int>)

/**
 * Surahs grouped by the juz they start in, from [startJuz] (the juz of each surah, by surah number from 1). A juz
 * in which no surah starts, such as juz 2 inside Al-Baqara, joins the label of the next group, so no group is empty.
 */
fun surahJuzGroups(startJuz: List<Int>, juzCount: Int): List<JuzGroup> {
    val groups = mutableListOf<JuzGroup>()
    var from = 1
    for (juz in 1..juzCount) {
        val surahs = startJuz.indices.filter { startJuz[it] == juz }.map { it + 1 }
        if (surahs.isEmpty()) continue
        groups += JuzGroup(from..juz, surahs)
        from = juz + 1
    }
    // A last juz with no surah start of its own still belongs to the last group.
    if (from <= juzCount && groups.isNotEmpty()) groups[groups.lastIndex] = groups.last().let { it.copy(juz = it.juz.first..juzCount) }
    return groups
}
