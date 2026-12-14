package dev.nkarlens.lens

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer

class LuminanceGridTest {

    @Test
    fun sizeIs192() {
        val buf = ByteBuffer.wrap(ByteArray(10 * 10))
        val grid = LuminanceGrid.fromY(buf, 10, 10, 10, 1)
        assertEquals(192, grid.size)
    }

    @Test
    fun uniformZeroAllZero() {
        val w = 16
        val h = 12
        val buf = ByteBuffer.wrap(ByteArray(w * h))
        val grid = LuminanceGrid.fromY(buf, w, h, w, 1)
        for (v in grid) assertEquals(0.0, v, 1e-9)
    }

    @Test
    fun uniformMaxAllOne() {
        val w = 16
        val h = 12
        val arr = ByteArray(w * h) { 0xFF.toByte() }
        val buf = ByteBuffer.wrap(arr)
        val grid = LuminanceGrid.fromY(buf, w, h, w, 1)
        for (v in grid) assertEquals(1.0, v, 1e-9)
    }

    @Test
    fun leftHalfBrightRightHalfDark() {
        val w = 16
        val h = 12
        val arr = ByteArray(w * h)
        for (y in 0 until h) {
            for (x in 0 until w) {
                arr[y * w + x] = if (x < w / 2) 0xFF.toByte() else 0x00.toByte()
            }
        }
        val buf = ByteBuffer.wrap(arr)
        val grid = LuminanceGrid.fromY(buf, w, h, w, 1)
        // left cells ~1.0, right cells ~0.0
        for (cy in 0 until LuminanceGrid.ROWS) {
            for (cx in 0 until LuminanceGrid.COLS) {
                val v = grid[cy * LuminanceGrid.COLS + cx]
                if (cx < LuminanceGrid.COLS / 2) {
                    assertTrue("left cell $cx,$cy expected ~1 got $v", v > 0.9)
                } else {
                    assertTrue("right cell $cx,$cy expected ~0 got $v", v < 0.1)
                }
            }
        }
    }

    @Test
    fun uniformLumaFillsTheGrid() {
        val grid = LuminanceGrid.fromLuma(IntArray(64 * 64) { 128 }, 64, 64)
        assertEquals(128.0 / 255.0, grid[0], 1e-9)
        assertEquals(128.0 / 255.0, grid.last(), 1e-9)
    }
}