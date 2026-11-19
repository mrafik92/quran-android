package io.github.mrafik92.quran

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test
import java.nio.ByteBuffer

class TajweedFontTest {
    private val entries = 16
    private val cpal = 12 + 2 * 16

    /** A font with a 'glyf' placeholder and a CPAL table of two palettes, each entry colored (palette, entry, 7, 255). */
    private fun font(): ByteArray {
        val records = cpal + 12 + 2 * 2
        val buffer = ByteBuffer.allocate(records + 2 * entries * 4)
        buffer.putInt(0, 0x00010000).putShort(4, 2)
        buffer.putInt(12, 0x676C7966).putInt(20, 0) // 'glyf'
        buffer.putInt(28, 0x4350414C).putInt(36, cpal) // 'CPAL'
        buffer.putShort(cpal + 2, entries.toShort()).putShort(cpal + 4, 2).putShort(cpal + 6, (2 * entries).toShort())
        buffer.putInt(cpal + 8, records - cpal).putShort(cpal + 12, 0).putShort(cpal + 14, entries.toShort())
        for (palette in 0 until 2) for (entry in 0 until entries) {
            val at = records + (palette * entries + entry) * 4
            buffer.put(at, palette.toByte()).put(at + 1, entry.toByte()).put(at + 2, 7).put(at + 3, -1)
        }
        return buffer.array()
    }

    private fun color(bytes: ByteArray, entry: Int): List<Int> {
        val buffer = ByteBuffer.wrap(bytes)
        val start = buffer.getShort(cpal + 12).toInt()
        val at = cpal + buffer.getInt(cpal + 8) + (start + entry) * 4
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
        assertArrayEquals(
            untouched.copyOfRange(records, records + entries * 4),
            bytes.copyOfRange(records, records + entries * 4)
        )
    }
}
