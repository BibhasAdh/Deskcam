package com.homelab.deskcam.stream

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class Nv21Test {
    // A 4x2 frame. Y values 1..8 row by row; chroma is a 2x1 grid of (V,U) pairs: (10,11), (20,21).
    private val w = 4
    private val h = 2
    private val src = byteArrayOf(
        1, 2, 3, 4,
        5, 6, 7, 8,
        10, 11, 20, 21,
    )

    @Test
    fun identityReturnsSameData() {
        val f = Nv21.transform(src, w, h, 0, false)
        assertArrayEquals(src, f.data)
        assertEquals(4, f.width)
    }

    @Test
    fun rotate90Clockwise() {
        val f = Nv21.transform(src, w, h, 90, false)
        assertEquals(2, f.width)
        assertEquals(4, f.height)
        // Rotating clockwise puts the bottom-left pixel at the top-left.
        val expectedY = byteArrayOf(
            5, 1,
            6, 2,
            7, 3,
            8, 4,
        )
        assertArrayEquals(expectedY, f.data.copyOfRange(0, 8))
        // Chroma grid 2x1 becomes 1x2: the first pair goes to the top row.
        assertArrayEquals(byteArrayOf(10, 11, 20, 21), f.data.copyOfRange(8, 12))
    }

    @Test
    fun rotate180() {
        val f = Nv21.transform(src, w, h, 180, false)
        assertArrayEquals(byteArrayOf(8, 7, 6, 5, 4, 3, 2, 1), f.data.copyOfRange(0, 8))
        assertArrayEquals(byteArrayOf(20, 21, 10, 11), f.data.copyOfRange(8, 12))
    }

    @Test
    fun rotate270() {
        val f = Nv21.transform(src, w, h, 270, false)
        assertArrayEquals(byteArrayOf(4, 8, 3, 7, 2, 6, 1, 5), f.data.copyOfRange(0, 8))
        assertArrayEquals(byteArrayOf(20, 21, 10, 11), f.data.copyOfRange(8, 12))
    }

    @Test
    fun mirrorFlipsHorizontallyAndKeepsVuOrder() {
        val f = Nv21.transform(src, w, h, 0, true)
        assertArrayEquals(byteArrayOf(4, 3, 2, 1, 8, 7, 6, 5), f.data.copyOfRange(0, 8))
        assertArrayEquals(byteArrayOf(20, 21, 10, 11), f.data.copyOfRange(8, 12))
    }

    @Test
    fun rotate90ThenMirror() {
        val f = Nv21.transform(src, w, h, 90, true)
        assertArrayEquals(byteArrayOf(1, 5, 2, 6, 3, 7, 4, 8), f.data.copyOfRange(0, 8))
    }
}
