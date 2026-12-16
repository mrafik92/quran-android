package io.github.mrafik92.quran

/**
 * The ayat to shade from the lines of the Qur'an QA 2023 Task A passage collection, alternating by passage and
 * starting plain in each surah.
 */
fun passageShading(lines: Sequence<String>): Set<VerseKey> {
    var chapter = 0
    var shaded = false
    val assigned = mutableSetOf<VerseKey>()
    return buildSet {
        for (line in lines) {
            if (line.isBlank()) continue
            val (surah, first, last) = line.substringBefore('\t').split(':', '-').map(String::toInt)
            shaded = surah == chapter && !shaded
            chapter = surah
            for (ayah in first..last) {
                val key = VerseKey(surah, ayah)
                // A few published ranges overlap. Give the earlier passage priority.
                if (assigned.add(key) && shaded) add(key)
            }
        }
    }
}
