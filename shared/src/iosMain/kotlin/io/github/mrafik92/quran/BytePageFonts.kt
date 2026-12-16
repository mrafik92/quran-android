package io.github.mrafik92.quran

import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.text.platform.Font
import okio.FileNotFoundException
import okio.buffer
import okio.use

/**
 * Page fonts made from their bytes, the tajweed fonts recolored in memory. Each has a font resolver of its own, so
 * its typeface is freed once nothing holds the page; see [PageFont].
 */
class BytePageFonts(private val assets: AppAssets) : PageFonts {
    override fun plain(path: String): PageFont = font(path, read(path))

    override fun tajweed(path: String, dark: Boolean): PageFont {
        val bytes = read(path)
        recolorTajweedFont(bytes, if (dark) DarkMushaf.ink.toArgb() else null)
        return font(if (dark) "$path:dark" else path, bytes)
    }

    private fun read(path: String): ByteArray =
        (assets.open(path) ?: throw FileNotFoundException(path)).buffer().use { it.readByteArray() }

    private fun font(identity: String, bytes: ByteArray) =
        PageFont.of(FontFamily(Font(identity, bytes)), bytes, createFontFamilyResolver())
}
