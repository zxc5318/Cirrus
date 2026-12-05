package com.cloudy.android.ui.theme

import org.junit.Assert.*
import org.junit.Test

class DesktopCoverPaletteTest {
    // Reference backdrop_silk_test.go: a flat cover supplies only its ground.
    @Test fun flatAndGrayCoversStayTheirOwnColor() {
        val red = 0xFFDC2814.toInt()
        assertEquals(listOf(0xFFDC2814L), DesktopCoverPalette.extract(IntArray(1024) { red }))
        assertEquals(0xFFDC2814L, DesktopCoverPalette.dominant(IntArray(576) { red }))
        // artwork.go truncates the accumulated floating-point mean (128 becomes 127 here).
        assertEquals(0xFF7F7F7FL, DesktopCoverPalette.dominant(IntArray(576) { 0xFF808080.toInt() }))
        assertTrue(DesktopCoverPalette.extract(IntArray(15)).isEmpty())
    }

    @Test fun paletteKeepsGroundAndContrastingColorsDeterministically() {
        val pixels = IntArray(1024) { if (it < 700) 0xFF303030.toInt() else if (it < 900) 0xFFEF3020.toInt() else 0xFF2060E0.toInt() }
        val palette = DesktopCoverPalette.extract(pixels)
        assertEquals(0xFF303030L, palette.first())
        assertEquals(setOf(0xFF303030L, 0xFFEF3020L, 0xFF2060E0L), palette.toSet())
        assertEquals(palette, DesktopCoverPalette.extract(pixels))
    }

    @Test fun thumbnailUsesBoxAverages() {
        val pixels = intArrayOf(0xFF000000.toInt(), 0xFFFFFFFF.toInt(), 0xFFFF0000.toInt(), 0xFF00FF00.toInt())
        assertArrayEquals(intArrayOf(0xFF7F7F3F.toInt()), DesktopCoverPalette.shrink(pixels, 2, 2, 1))
    }
}
