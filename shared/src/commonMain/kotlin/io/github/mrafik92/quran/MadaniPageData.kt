package io.github.mrafik92.quran

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.text.font.FontFamily
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.int
import okio.buffer
import okio.use

data class MadaniWord(val key: VerseKey, val position: Int, val glyphs: String, val marker: Boolean)

sealed interface MadaniLine {
    data class Text(val words: List<MadaniWord>, val centered: Boolean) : MadaniLine
    data class Heading(val surah: Int) : MadaniLine
    data object Basmala : MadaniLine
}

/**
 * A page's QCF font: [family] for Compose, and its [ascent] (negative) and [descent] per em from the font's own
 * tables, the line metrics the page centers each line of words on.
 *
 * [resolver], when set, is the font's own font resolver, which lays out and draws it instead of the composition's.
 * Compose on Apple platforms registers every font a resolver loads with Skia for as long as the resolver lives, so
 * reading through the mushaf would keep all 604 page fonts in memory. A resolver per page font lets each go with
 * its page.
 */
class PageFont(
    val family: FontFamily,
    val ascent: Float,
    val descent: Float,
    private val resolver: FontFamily.Resolver? = null
) {
    /** The resolver to lay out [family] with: the font's own, or else [fallback]. */
    fun resolverOr(fallback: FontFamily.Resolver): FontFamily.Resolver = resolver ?: fallback

    /** The resolver to lay out [family] with: the font's own, or else the composition's. */
    val layoutResolver: FontFamily.Resolver
        @Composable get() = resolver ?: LocalFontFamilyResolver.current

    /**
     * The baseline that centers the font's line on [centerY] at [size] pixels, halfway between its ascent and
     * descent. The arithmetic follows how Skia scales a font's metrics, so lines land on the same pixels.
     */
    fun centeredBaseline(size: Float, centerY: Float): Float = centerY - (ascent * size + descent * size) / 2

    companion object {
        /** The font in [bytes], read for its line metrics: the `hhea` ascender and descender over the `head` em. */
        fun of(family: FontFamily, bytes: ByteArray, resolver: FontFamily.Resolver? = null): PageFont {
            val em = bytes.u16(bytes.table("head") + 18).toFloat()
            val hhea = bytes.table("hhea")
            return PageFont(family, -bytes.s16(hhea + 4).toFloat() / em, -bytes.s16(hhea + 6).toFloat() / em, resolver)
        }
    }
}

/**
 * Turns the page font files into Compose fonts. Android loads them from the APK's assets, and the tajweed fonts
 * from a recolored copy in its cache, since it has no font from bytes. Apple platforms load them from their bytes.
 */
interface PageFonts {
    /** The QCF V2 page font at [path] in the app's assets. */
    fun plain(path: String): PageFont

    /** The QCF V4 tajweed page font at [path] in the app's assets, recolored by [recolorTajweedFont] for [dark]. */
    fun tajweed(path: String, dark: Boolean): PageFont
}

/** A page's lines and the page's own QCF font, [font], which is the tajweed copy when [tajweed]. */
data class MadaniPage(val lines: List<MadaniLine>, val font: PageFont, val tajweed: Boolean) {
    companion object {
        const val Folder = "madani-local"

        // QCF V4 page fonts draw the same V2 glyph codes with the Complex's tajweed colors (COLR/CPAL).
        fun hasTajweed(assets: AppAssets) = assets.exists("$Folder/tajweed/p1.ttf")

        /** Whether the local page layout is present, so words can be long-pressed for their meaning. */
        fun hasPages(assets: AppAssets) = assets.exists("$Folder/page-001.json")

        /** Reads [page] from the local Madani layout, or returns null when the layout or its font is missing. */
        fun read(assets: AppAssets, fonts: PageFonts, page: Int, tajweed: Boolean, dark: Boolean): MadaniPage? {
            val json = assets.open("$Folder/page-${page.toString().padStart(3, '0')}.json")
                ?.buffer()?.use { it.readUtf8() }
                ?: return null
            val tajweedPath = "$Folder/tajweed/p$page.ttf".takeIf { tajweed && assets.exists(it) }
            val font = when {
                tajweedPath != null -> fonts.tajweed(tajweedPath, dark)
                assets.exists("$Folder/p$page.ttf") -> fonts.plain("$Folder/p$page.ttf")
                else -> return null
            }
            return MadaniPage(madaniLines(json), font, tajweed = tajweedPath != null)
        }
    }
}

/** Whether the app's assets include [path]. */
fun AppAssets.exists(path: String): Boolean = open(path)?.use { true } ?: false

/** The lines of a page in the KFGQPC layout's JSON: words with their QCF V2 glyphs, surah headings and basmalas. */
fun madaniLines(json: String): List<MadaniLine> {
    val lines = Json.parseToJsonElement(json).obj().field("lines") as? JsonArray ?: error("lines is not an array")
    return lines.mapNotNull { element ->
        val line = element.obj()
        when (line.field("type").text()) {
            "text" -> MadaniLine.Text(
                words = (line.field("words") as? JsonArray ?: error("words is not an array")).map { item ->
                    val word = item.obj()
                    val (surah, ayah, position) = word.field("location").text().split(':')
                    MadaniWord(
                        VerseKey(surah.toInt(), ayah.toInt()),
                        position.toInt(),
                        word.field("qpcV2").text(),
                        word["kind"]?.text() == "marker"
                    )
                },
                centered = (line["centered"] as? JsonPrimitive)?.booleanOrNull ?: false
            )
            "surah_name" -> MadaniLine.Heading((line.field("decor").obj().field("surah") as JsonPrimitive).int)
            "basmallah" -> MadaniLine.Basmala
            else -> null
        }
    }
}

private fun JsonElement.obj(): JsonObject = this as? JsonObject ?: error("Not an object")
private fun JsonObject.field(name: String): JsonElement = get(name)?.takeUnless { it is JsonNull } ?: error("No value for $name")
private fun JsonElement.text(): String = (this as? JsonPrimitive)?.content ?: toString()

/** The glyphs of every word on the page, in reading order. */
fun MadaniPage.glyphs(): List<String> = lines.flatMap { (it as? MadaniLine.Text)?.words.orEmpty() }.map { it.glyphs }

/** CPAL entry the QCF V4 fonts use only for the outline boxes and ovals around small marks. */
const val TajweedFrameColor = 14

/**
 * Recolors a QCF V4 font in place, because neither Android nor Compose can pick a font's palette or override a
 * palette entry.
 *
 * - Palette entry [TajweedFrameColor] only paints thin boxes and ovals around small marks (tanween, small waw
 *   and ya, pause marks). They are absent from the printed mushaf and the V2 fonts, so the copy makes that
 *   entry transparent.
 * - The fonts paint base letters from palette 0, which is black. Palette 1 is the fonts' own dark-mode palette,
 *   so with [darkInk] (an ARGB color) palette 0 points at palette 1's colors, with [darkInk] as the base letter
 *   color.
 */
fun recolorTajweedFont(bytes: ByteArray, darkInk: Int?) {
    val cpal = bytes.table("CPAL")
    val entries = bytes.u16(cpal + 2)
    val palettes = bytes.u16(cpal + 4)
    val records = cpal + bytes.u32(cpal + 8)
    // Color records are stored as blue, green, red, alpha.
    fun record(palette: Int, entry: Int) = records + (bytes.u16(cpal + 12 + palette * 2) + entry) * 4
    if (darkInk != null) {
        check(palettes >= 2) { "No dark palette in the font" }
        bytes[cpal + 12] = bytes[cpal + 14]
        bytes[cpal + 13] = bytes[cpal + 15]
        val base = record(0, 0)
        bytes[base] = (darkInk and 0xFF).toByte()
        bytes[base + 1] = (darkInk shr 8 and 0xFF).toByte()
        bytes[base + 2] = (darkInk shr 16 and 0xFF).toByte()
        bytes[base + 3] = 0xFF.toByte()
    }
    if (TajweedFrameColor < entries) bytes[record(0, TajweedFrameColor) + 3] = 0
}

// OpenType is big-endian. Offsets in a table directory are from the start of the font.
private fun ByteArray.u16(at: Int) = (this[at].toInt() and 0xFF) shl 8 or (this[at + 1].toInt() and 0xFF)
private fun ByteArray.s16(at: Int) = u16(at).toShort().toInt()
private fun ByteArray.u32(at: Int) = u16(at) shl 16 or u16(at + 2)

/** The offset of the font's [tag] table. */
private fun ByteArray.table(tag: String): Int = (0 until u16(4)).map { 12 + it * 16 }
    .firstOrNull { record -> tag.indices.all { this[record + it] == tag[it].code.toByte() } }
    ?.let { u32(it + 8) }
    ?: error(if (tag == "CPAL") "No color palette in the font" else "No $tag table in the font")
