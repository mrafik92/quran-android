package io.github.mrafik92.quran

import android.content.res.AssetManager
import java.io.FileNotFoundException

internal fun readPassageShading(assets: AssetManager): Set<VerseKey>? {
    val source = try {
        assets.open("thematic-local/QQA23_TaskA_QPC_v1.1.tsv")
    } catch (_: FileNotFoundException) {
        return null
    }
    return source.bufferedReader().useLines { lines ->
        var chapter = 0
        var shaded = false
        val assigned = mutableSetOf<VerseKey>()
        buildSet {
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
}
