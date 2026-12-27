package dev.nkarlens.ocr.paddle

import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

data class TensorInput(val data: FloatArray, val width: Int, val height: Int)

object DetPreprocess {

    const val MIN_SIDE_LEN = 30
    const val LETTERBOX_RATIO = 8.0
    const val STRETCH_STEP = 32

    // Letterbox pad color: opaque black. Its channel bytes are 0, which
    // normalize to exactly the same floats as the zero-filled padding the
    // desktop reference uses.
    private const val BLACK = 0xFF000000.toInt()

    // ImageNet mean/std in BGR order; each LUT holds the exact Float result
    // of `(v / 255f - mean) / std` for every byte value.
    private val LUT_B = FloatArray(256) { (it / 255f - 0.406f) / 0.225f }
    private val LUT_G = FloatArray(256) { (it / 255f - 0.456f) / 0.224f }
    private val LUT_R = FloatArray(256) { (it / 255f - 0.485f) / 0.229f }

    fun preprocess(pixels: IntArray, width: Int, height: Int, targetLongSide: Int): TensorInput {
        var w = width
        var h = height

        val longSide = max(w, h)
        if (longSide > targetLongSide && longSide > 0) {
            w = max(1, w * targetLongSide / longSide)
            h = max(1, h * targetLongSide / longSide)
        }

        // The pixels stay packed (ARGB ints) through every resize stage and are
        // separated into channels only at the final det-input size. Expanding
        // three full-resolution channel IntArrays first peaked at ~113 MB for a
        // 4096x2310 photo. Each packed resize applies the same per-channel
        // bilinear expression as [bilinearResizeChannel], so the pipeline is
        // bit-identical to the channel-per-channel version.
        var packed = if (pixels.size == width * height) pixels else {
            IntArray(width * height) { i -> if (i < pixels.size) pixels[i] else 0 }
        }
        if (w != width || h != height) {
            packed = bilinearResizePacked(packed, width, height, w, h)
        }

        if (min(w, h) < MIN_SIDE_LEN && min(w, h) > 0) {
            val factor = MIN_SIDE_LEN.toDouble() / min(w, h)
            val nw = max(MIN_SIDE_LEN, (w * factor).toInt())
            val nh = max(MIN_SIDE_LEN, (h * factor).toInt())
            packed = bilinearResizePacked(packed, w, h, nw, nh)
            w = nw
            h = nh
        }

        if (h <= MIN_SIDE_LEN || (h > 0 && w.toDouble() / h > LETTERBOX_RATIO)) {
            val paddedH = max(MIN_SIDE_LEN + 1, ceil(w / LETTERBOX_RATIO).toInt())
            val newPacked = IntArray(w * paddedH) { BLACK }
            for (y in 0 until h) {
                System.arraycopy(packed, y * w, newPacked, y * w, w)
            }
            packed = newPacked
            h = paddedH
        }

        val sw = ceil(w / STRETCH_STEP.toDouble()).toInt() * STRETCH_STEP
        val sh = ceil(h / STRETCH_STEP.toDouble()).toInt() * STRETCH_STEP
        if (sw != w || sh != h) {
            packed = bilinearResizePacked(packed, w, h, sw, sh)
            w = sw
            h = sh
        }

        // BGR CHW at det-input size: ImageNet constants in BGR order.
        // Channel 0 reads the packed blue byte, 2 the red one. Lookup tables
        // precompute the exact same per-byte float expression; the per-pixel
        // loop then only does three table reads (bit-identical output).
        val data = FloatArray(3 * w * h)
        val wh = w * h
        for (i in 0 until wh) {
            val p = packed[i]
            data[i] = LUT_B[p and 0xFF]
            data[wh + i] = LUT_G[(p shr 8) and 0xFF]
            data[2 * wh + i] = LUT_R[(p shr 16) and 0xFF]
        }
        return TensorInput(data, w, h)
    }

    /**
     * Point-sampled bilinear resize of a packed ARGB [IntArray]. Per channel this
     * computes exactly the expression [bilinearResizeChannel] computes, so packed
     * and per-channel resizes agree bit for bit. Output pixels are opaque.
     * Internal for the bit-exactness unit test in this module.
     */
    internal fun bilinearResizePacked(src: IntArray, srcW: Int, srcH: Int, dstW: Int, dstH: Int): IntArray {
        if (srcW <= 0 || srcH <= 0) return IntArray(dstW * dstH) { BLACK }
        if (srcW == dstW && srcH == dstH) return src.copyOf()
        val dst = IntArray(dstW * dstH)
        val xScale = srcW.toDouble() / dstW
        val yScale = srcH.toDouble() / dstH
        for (dy in 0 until dstH) {
            val sy = (dy + 0.5) * yScale - 0.5
            val y0f = floor(sy).toInt().coerceIn(0, srcH - 1)
            val y1 = (y0f + 1).coerceAtMost(srcH - 1)
            val wy = (sy - y0f).coerceIn(0.0, 1.0)
            val wy0 = 1.0 - wy
            val wy1 = wy
            for (dx in 0 until dstW) {
                val sx = (dx + 0.5) * xScale - 0.5
                val x0f = floor(sx).toInt().coerceIn(0, srcW - 1)
                val x1 = (x0f + 1).coerceAtMost(srcW - 1)
                val wx = (sx - x0f).coerceIn(0.0, 1.0)
                val wx0 = 1.0 - wx
                val wx1 = wx
                val i00 = src[y0f * srcW + x0f]
                val i01 = src[y0f * srcW + x1]
                val i10 = src[y1 * srcW + x0f]
                val i11 = src[y1 * srcW + x1]
                dst[dy * dstW + dx] = mixArgb(i00, i01, i10, i11, wx0, wx1, wy0, wy1)
            }
        }
        return dst
    }

    private fun mixArgb(i00: Int, i01: Int, i10: Int, i11: Int, wx0: Double, wx1: Double, wy0: Double, wy1: Double): Int {
        // Inline the three identical channel expressions (same operation order
        // and rounding as the per-channel bilinear reference).
        val r = (wy0 * (wx0 * ((i00 shr 16) and 0xFF) + wx1 * ((i01 shr 16) and 0xFF)) +
            wy1 * (wx0 * ((i10 shr 16) and 0xFF) + wx1 * ((i11 shr 16) and 0xFF))).roundToInt().coerceIn(0, 255)
        val g = (wy0 * (wx0 * ((i00 shr 8) and 0xFF) + wx1 * ((i01 shr 8) and 0xFF)) +
            wy1 * (wx0 * ((i10 shr 8) and 0xFF) + wx1 * ((i11 shr 8) and 0xFF))).roundToInt().coerceIn(0, 255)
        val b = (wy0 * (wx0 * (i00 and 0xFF) + wx1 * (i01 and 0xFF)) +
            wy1 * (wx0 * (i10 and 0xFF) + wx1 * (i11 and 0xFF))).roundToInt().coerceIn(0, 255)
        return (0xFF000000.toInt() or (r shl 16) or (g shl 8) or b)
    }

    fun bilinearResizeChannel(src: IntArray, srcW: Int, srcH: Int, dstW: Int, dstH: Int): IntArray {
        if (srcW <= 0 || srcH <= 0) return IntArray(dstW * dstH)
        if (srcW == dstW && srcH == dstH) return src.copyOf()
        val dst = IntArray(dstW * dstH)
        val xScale = srcW.toDouble() / dstW
        val yScale = srcH.toDouble() / dstH
        for (dy in 0 until dstH) {
            val sy = (dy + 0.5) * yScale - 0.5
            val y0f = floor(sy).toInt().coerceIn(0, srcH - 1)
            val y1 = (y0f + 1).coerceAtMost(srcH - 1)
            val wy = (sy - y0f).coerceIn(0.0, 1.0)
            val wy0 = 1.0 - wy
            val wy1 = wy
            for (dx in 0 until dstW) {
                val sx = (dx + 0.5) * xScale - 0.5
                val x0f = floor(sx).toInt().coerceIn(0, srcW - 1)
                val x1 = (x0f + 1).coerceAtMost(srcW - 1)
                val wx = (sx - x0f).coerceIn(0.0, 1.0)
                val wx0 = 1.0 - wx
                val wx1 = wx
                val i00 = src[y0f * srcW + x0f]
                val i01 = src[y0f * srcW + x1]
                val i10 = src[y1 * srcW + x0f]
                val i11 = src[y1 * srcW + x1]
                val v = wy0 * (wx0 * i00 + wx1 * i01) + wy1 * (wx0 * i10 + wx1 * i11)
                dst[dy * dstW + dx] = v.roundToInt().coerceIn(0, 255)
            }
        }
        return dst
    }
}
