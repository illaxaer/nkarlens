package dev.nkarlens.lens

import java.nio.ByteBuffer

/**
 * Pure-Kotlin luminance grid computed from a CameraX Y plane. No Bitmap, no getPixel.
 * 16x12 cells, each a mean of sampled Y values normalised to 0..1.
 */
object LuminanceGrid {
    const val COLS = 16
    const val ROWS = 12

    fun fromY(buffer: ByteBuffer, width: Int, height: Int, rowStride: Int, pixelStride: Int): DoubleArray {
        val grid = DoubleArray(COLS * ROWS)
        if (width <= 0 || height <= 0 || rowStride <= 0 || pixelStride <= 0) return grid

        val stepX = (width / (COLS * 8)).coerceAtLeast(1)
        val stepY = (height / (ROWS * 8)).coerceAtLeast(1)

        for (cy in 0 until ROWS) {
            for (cx in 0 until COLS) {
                val x0 = cx * width / COLS
                val x1 = (cx + 1) * width / COLS
                val y0 = cy * height / ROWS
                val y1 = (cy + 1) * height / ROWS
                var sum = 0.0
                var count = 0
                var y = y0
                while (y < y1) {
                    var x = x0
                    while (x < x1) {
                        val idx = y * rowStride + x * pixelStride
                        if (idx >= 0 && idx < buffer.capacity()) {
                            val v = buffer.get(idx).toInt() and 0xFF
                            sum += v / 255.0
                            count++
                        }
                        x += stepX
                    }
                    y += stepY
                }
                grid[cy * COLS + cx] = if (count > 0) sum / count else 0.0
            }
        }
        return grid
    }

    /** Same 16×12 cell averaging as [fromY], for luma already in 0..255. */
    fun fromLuma(luma: IntArray, width: Int, height: Int): DoubleArray {
        val grid = DoubleArray(COLS * ROWS)
        if (width <= 0 || height <= 0 || luma.size < width * height) return grid

        val stepX = (width / (COLS * 8)).coerceAtLeast(1)
        val stepY = (height / (ROWS * 8)).coerceAtLeast(1)

        for (cy in 0 until ROWS) {
            for (cx in 0 until COLS) {
                val x0 = cx * width / COLS
                val x1 = (cx + 1) * width / COLS
                val y0 = cy * height / ROWS
                val y1 = (cy + 1) * height / ROWS
                var sum = 0.0
                var count = 0
                var y = y0
                while (y < y1) {
                    var x = x0
                    while (x < x1) {
                        val v = luma[y * width + x].coerceIn(0, 255)
                        sum += v / 255.0
                        count++
                        x += stepX
                    }
                    y += stepY
                }
                grid[cy * COLS + cx] = if (count > 0) sum / count else 0.0
            }
        }
        return grid
    }
}