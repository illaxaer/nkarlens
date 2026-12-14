package dev.nkarlens.lens

import android.graphics.Bitmap

/**
 * Sharpness metric for startup frame gating.
 *
 * The score is the variance of a 4-neighbour Laplacian on luma downsampled to
 * at most [MAX_SIDE] px. Flat or very small images score 0, so a disabled
 * threshold never relies on noise.
 */
object FrameSharpness {
    private const val MAX_SIDE = 160

    /** Returns a copy of [luma] constrained to [width] × [height]. */
    fun fromLuma(luma: IntArray, width: Int, height: Int): IntArray {
        val size = width.coerceAtLeast(0) * height.coerceAtLeast(0)
        return if (luma.size == size) luma.copyOf() else IntArray(size)
    }

    /** Extracts the Y plane as luma 0..255, honouring row/pixel strides. */
    fun fromY(
        buffer: java.nio.ByteBuffer,
        width: Int,
        height: Int,
        rowStride: Int,
        pixelStride: Int,
    ): IntArray {
        val out = IntArray(width.coerceAtLeast(0) * height.coerceAtLeast(0))
        if (width <= 0 || height <= 0 || rowStride <= 0 || pixelStride <= 0) return out
        for (y in 0 until height) {
            val row = y * rowStride
            for (x in 0 until width) {
                val idx = row + x * pixelStride
                if (idx >= 0 && idx < buffer.capacity()) {
                    out[y * width + x] = buffer.get(idx).toInt() and 0xFF
                }
            }
        }
        return out
    }

    /** Reads ARGB pixels and converts them to luma 0..255. */
    fun fromBitmap(bitmap: Bitmap): IntArray {
        val width = bitmap.width
        val height = bitmap.height
        val pixels = IntArray(width * height)
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
        return IntArray(pixels.size) { i ->
            val p = pixels[i]
            (((p shr 16) and 0xFF) * 299 + ((p shr 8) and 0xFF) * 587 + (p and 0xFF) * 114) / 1000
        }
    }

    /** Variance of the 4-neighbour Laplacian over the interior of [luma]. */
    fun score(luma: IntArray, width: Int, height: Int): Double {
        if (width < 3 || height < 3 || luma.size < width * height) return 0.0
        val (data, w, h) = downsample(luma, width, height)
        if (w < 3 || h < 3) return 0.0
        var sum = 0.0
        var sumSq = 0.0
        var count = 0
        for (y in 1 until h - 1) {
            val row = y * w
            for (x in 1 until w - 1) {
                val i = row + x
                val laplacian = 4.0 * data[i] - data[i - 1] - data[i + 1] - data[i - w] - data[i + w]
                sum += laplacian
                sumSq += laplacian * laplacian
                count++
            }
        }
        if (count == 0) return 0.0
        val mean = sum / count
        return (sumSq / count - mean * mean).coerceAtLeast(0.0)
    }

    private fun downsample(luma: IntArray, width: Int, height: Int): Triple<IntArray, Int, Int> {
        val longSide = maxOf(width, height)
        if (longSide <= MAX_SIDE) {
            return Triple(luma.copyOf(width * height), width, height)
        }
        val scale = MAX_SIDE.toDouble() / longSide
        val dstW = (width * scale).toInt().coerceIn(3, MAX_SIDE)
        val dstH = (height * scale).toInt().coerceIn(3, MAX_SIDE)
        val out = IntArray(dstW * dstH)
        for (dy in 0 until dstH) {
            val y0 = dy * height / dstH
            val y1 = ((dy + 1) * height / dstH).coerceAtLeast(y0 + 1)
            for (dx in 0 until dstW) {
                val x0 = dx * width / dstW
                val x1 = ((dx + 1) * width / dstW).coerceAtLeast(x0 + 1)
                var sum = 0
                var count = 0
                for (y in y0 until y1) {
                    val row = y * width
                    for (x in x0 until x1) {
                        sum += luma[row + x]
                        count++
                    }
                }
                out[dy * dstW + dx] = if (count > 0) sum / count else 0
            }
        }
        return Triple(out, dstW, dstH)
    }
}
