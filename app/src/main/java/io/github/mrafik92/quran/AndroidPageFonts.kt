package io.github.mrafik92.quran

import android.content.Context
import android.content.res.AssetManager
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import java.io.File

/**
 * Page fonts on Android, which has no Compose font from bytes: the V2 fonts straight from the APK's assets, and the
 * tajweed fonts from a recolored copy written to the cache once per page and theme.
 */
class AndroidPageFonts(private val assets: AssetManager, private val cacheDir: File) : PageFonts {
    constructor(context: Context) : this(context.assets, context.cacheDir)

    override fun plain(path: String): PageFont =
        PageFont.of(FontFamily(Font(path, assets)), assets.open(path).use { it.readBytes() })

    override fun tajweed(path: String, dark: Boolean): PageFont {
        val file = tajweedFont(path, dark)
        return PageFont.of(FontFamily(Font(file)), file.readBytes())
    }

    /** The cached copy of the tajweed font at [fontPath], recolored for [dark], written on first use. */
    private fun tajweedFont(fontPath: String, dark: Boolean): File =
        // The study view loads the same page for each of its ayat at once, so only one load writes a copy at a time.
        synchronized(TajweedCacheLock) {
            // Bump the folder version when the recoloring changes, so older cached copies are not reused.
            val folder = File(cacheDir, "tajweed-v2/${if (dark) "dark" else "light"}")
            val target = File(folder, fontPath.substringAfterLast('/'))
            if (target.isFile) return target
            File(cacheDir, "tajweed-dark").takeIf { it.exists() }?.deleteRecursively()
            val bytes = assets.open(fontPath).use { it.readBytes() }
            recolorTajweedFont(bytes, if (dark) DarkMushaf.ink.toArgb() else null)
            folder.mkdirs()
            val partial = File.createTempFile(target.name, ".part", folder)
            try {
                partial.writeBytes(bytes)
                check(partial.renameTo(target)) { "Could not cache $target" }
            } finally {
                partial.delete()
            }
            target
        }

    private companion object {
        val TajweedCacheLock = Any()
    }
}

/** Reads [page] from the APK's local Madani layout, as [MadaniPage.read] does. */
fun MadaniPage.Companion.read(context: Context, page: Int, tajweed: Boolean, dark: Boolean): MadaniPage? =
    read(AndroidAssets(context.assets), AndroidPageFonts(context), page, tajweed, dark)

fun MadaniPage.Companion.hasTajweed(assets: AssetManager) = hasTajweed(AndroidAssets(assets))

fun MadaniPage.Companion.hasPages(assets: AssetManager) = hasPages(AndroidAssets(assets))
