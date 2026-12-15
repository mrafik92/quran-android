package io.github.mrafik92.quran

import android.content.res.AssetManager
import java.io.FileNotFoundException

internal fun readPassageShading(assets: AssetManager): Set<VerseKey>? {
    val source = try {
        assets.open("thematic-local/QQA23_TaskA_QPC_v1.1.tsv")
    } catch (_: FileNotFoundException) {
        return null
    }
    return source.bufferedReader().useLines(::passageShading)
}
