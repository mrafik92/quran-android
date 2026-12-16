package io.github.mrafik92.quran

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.LayoutDirection
import okio.Path.Companion.toPath
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * The page reader drawn in the simulator from the local Madani assets, as the iOS app will draw it. Skipped in a
 * checkout without them.
 */
@OptIn(ExperimentalTestApi::class)
class MushafPageTest {
    private val root = TestAssetsPath.toPath()
    private val assets = AppAssets { path -> (root / path).takeIf(SystemFiles::exists)?.let(SystemFiles::source) }

    @Test
    fun tajweedPagesDrawTheirColours() {
        if (!MadaniPage.hasTajweed(assets)) return
        val plain = colouredPixels(drawPage(tajweed = false, "page2-plain"))
        val tajweed = colouredPixels(drawPage(tajweed = true, "page2-tajweed"))
        // The tajweed font's COLR layers colour page 2's letters and ayah markers; the plain font is ink and gold.
        assertTrue(tajweed > 2_000, "tajweed coloured pixels: $tajweed")
        assertTrue(plain < tajweed / 10, "plain coloured pixels: $plain, tajweed: $tajweed")
    }

    private fun drawPage(tajweed: Boolean, name: String): ImageBitmap {
        var image: ImageBitmap? = null
        runComposeUiTest {
            val quran = Quran.load(assets, MadaniPage.hasTajweed(assets))
            setContent {
                CompositionLocalProvider(
                    LocalMushafPalette provides LightMushaf,
                    LocalQuranPlatform provides TestPlatform(assets),
                    LocalLayoutDirection provides LayoutDirection.Rtl
                ) {
                    MaterialTheme(colorScheme = appColorScheme(LightMushaf), typography = AppTypography) {
                        MushafReader(
                            quran, initialPage = 1, selectedAyah = null, followAyah = null, shadedPassages = emptySet(),
                            tajweed = tajweed, onPage = {}, onAyah = {}, onSurahIndex = {}, zoom = null, onZoom = {},
                            onWord = {}, onBack = {}, actions = {}
                        )
                    }
                }
            }
            // The page is read off the main thread, so wait until its words are drawn.
            waitUntil(timeoutMillis = 30_000) { darkPixels(onRoot().captureToImage()) > 5_000 }
            image = onRoot().captureToImage().also { save(it, name) }
        }
        return image!!
    }

    private fun darkPixels(image: ImageBitmap) = count(image) { it.red < 0.3f && it.green < 0.3f && it.blue < 0.3f }

    private fun colouredPixels(image: ImageBitmap) =
        count(image) { maxOf(it.red, it.green, it.blue) - minOf(it.red, it.green, it.blue) > 0.5f }

    private fun count(image: ImageBitmap, matches: (Color) -> Boolean): Int {
        val pixels = image.toPixelMap()
        var count = 0
        for (y in 0 until pixels.height) for (x in 0 until pixels.width) if (matches(pixels[x, y])) count++
        return count
    }

    /** Keeps the drawing for a look by eye, in the simulator's temporary directory. */
    private fun save(image: ImageBitmap, name: String) {
        val png = Image.makeFromBitmap(image.asSkiaBitmap()).encodeToData(EncodedImageFormat.PNG) ?: return
        val path = SystemTemporaryDirectory / "$name.png"
        SystemFiles.write(path) { write(png.bytes) }
        println("Saved $path")
    }
}

/** Only what the page reader uses: the assets and the page fonts. */
private class TestPlatform(override val assets: AppAssets) : QuranPlatform {
    override val pageFonts = BytePageFonts(assets)
    override val player get() = error("Not used")
    override val downloads get() = error("Not used")
    override val recognition get() = error("Not used")
    override val microphone get() = error("Not used")
    override val filesDirectory get() = SystemTemporaryDirectory
    override fun online() = false
    override fun onMeteredNetwork() = false
    override fun freeBytes() = 0L
    override fun formatBytes(bytes: Long) = bytes.toString()
    override fun formatPercent(fraction: Float) = fraction.toString()
    override fun isScreenReaderOn() = false
    override fun announce(message: String) = Unit
    override fun showMessage(message: String) = Unit
    override fun keepScreenOn(on: Boolean) = Unit
    override fun hideSystemBars(hidden: Boolean) = Unit
    override fun logRecitation(message: () -> String) = Unit
}
