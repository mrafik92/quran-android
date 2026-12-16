package io.github.mrafik92.quran

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals

class TajweedFontTest {
    private val entries = 16
    private val cpal = 12 + 2 * 16

    private fun ByteArray.u16(at: Int, value: Int) {
        this[at] = (value shr 8).toByte()
        this[at + 1] = value.toByte()
    }

    private fun ByteArray.u32(at: Int, value: Int) {
        u16(at, value ushr 16)
        u16(at + 2, value and 0xFFFF)
    }

    private fun ByteArray.u16(at: Int) = (this[at].toInt() and 0xFF) shl 8 or (this[at + 1].toInt() and 0xFF)

    /** A font with a 'glyf' placeholder and a CPAL table of two palettes, each entry colored (palette, entry, 7, 255). */
    private fun font(): ByteArray {
        val records = cpal + 12 + 2 * 2
        val bytes = ByteArray(records + 2 * entries * 4)
        bytes.u32(0, 0x00010000)
        bytes.u16(4, 2)
        bytes.u32(12, 0x676C7966) // 'glyf'
        bytes.u32(20, 0)
        bytes.u32(28, 0x4350414C) // 'CPAL'
        bytes.u32(36, cpal)
        bytes.u16(cpal + 2, entries)
        bytes.u16(cpal + 4, 2)
        bytes.u16(cpal + 6, 2 * entries)
        bytes.u32(cpal + 8, records - cpal)
        bytes.u16(cpal + 12, 0)
        bytes.u16(cpal + 14, entries)
        for (palette in 0 until 2) for (entry in 0 until entries) {
            val at = records + (palette * entries + entry) * 4
            bytes[at] = palette.toByte()
            bytes[at + 1] = entry.toByte()
            bytes[at + 2] = 7
            bytes[at + 3] = -1
        }
        return bytes
    }

    private fun color(bytes: ByteArray, entry: Int): List<Int> {
        val start = bytes.u16(cpal + 12)
        val records = (bytes.u16(cpal + 8) shl 16) or bytes.u16(cpal + 10)
        val at = cpal + records + (start + entry) * 4
        return (0 until 4).map { bytes[at + it].toInt() and 0xFF }
    }

    @Test
    fun lightCopyHidesOnlyTheFrameColor() {
        val original = font()
        val bytes = original.copyOf()

        recolorTajweedFont(bytes, darkInk = null)

        assertEquals(listOf(0, TajweedFrameColor, 7, 0), color(bytes, TajweedFrameColor))
        for (entry in 0 until entries) if (entry != TajweedFrameColor) {
            assertEquals(listOf(0, entry, 7, 255), color(bytes, entry))
        }
        val changed = bytes.indices.filter { bytes[it] != original[it] }
        assertEquals(1, changed.size)
    }

    @Test
    fun darkCopyUsesDarkPaletteWithInkAndHiddenFrames() {
        val bytes = font()

        recolorTajweedFont(bytes, darkInk = 0xFF112233.toInt())

        // Records are stored blue, green, red, alpha.
        assertEquals(listOf(0x33, 0x22, 0x11, 255), color(bytes, 0))
        assertEquals(listOf(1, 3, 7, 255), color(bytes, 3))
        assertEquals(listOf(1, TajweedFrameColor, 7, 0), color(bytes, TajweedFrameColor))
        // Palette 0's own records are left alone.
        val untouched = font()
        val records = cpal + 16
        assertContentEquals(
            untouched.copyOfRange(records, records + entries * 4),
            bytes.copyOfRange(records, records + entries * 4)
        )
    }
}
