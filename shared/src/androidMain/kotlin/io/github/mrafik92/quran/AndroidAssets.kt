package io.github.mrafik92.quran

import android.content.res.AssetManager
import okio.Source
import okio.source
import java.io.FileNotFoundException

/** The APK's assets. A missing asset, such as the local Madani files in a CI build, opens as null. */
class AndroidAssets(private val assets: AssetManager) : AppAssets {
    override fun open(path: String): Source? = try {
        assets.open(path).source()
    } catch (_: FileNotFoundException) {
        null
    }
}
