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

    fun preprocess(pixels: IntArray, width: Int, height: Int, targetLongSide: Int): TensorInput {
        var w = width
        var h = height

        val longSide = max(w, h)
        if (longSide > targetLongSide && longSide > 0) {
            w = max(1, w * targetLongSide / longSide)
            h = max(1, h * targetLongSide / longSide)
        }

        var rgb = argbToChannels(pixels, width, height)
        if (w != width || h != height) {
            rgb = resizeChannels(rgb, width, height, w, h)
        }

        if (min(w, h) < MIN_SIDE_LEN && min(w, h) > 0) {
            val factor = MIN_SIDE_LEN.toDouble() / min(w, h)
            val nw = max(MIN_SIDE_LEN, (w * factor).toInt())
            val nh = max(MIN_SIDE_LEN, (h * factor).toInt())
            rgb = resizeChannels(rgb, w, h, nw, nh)
            w = nw
            h = nh
        }

        if (h <= MIN_SIDE_LEN || (h > 0 && w.toDouble() / h > LETTERBOX_RATIO)) {
            val paddedH = max(MIN_SIDE_LEN + 1, ceil(w / LETTERBOX_RATIO).toInt())
            val newRgb = arrayOf(IntArray(w * paddedH), IntArray(w * paddedH), IntArray(w * paddedH))
            for (c in 0..2) {
                for (y in 0 until h) {
                    System.arraycopy(rgb[c], y * w, newRgb[c], y * w, w)
                }
            }
            rgb = newRgb
            h = paddedH
        }

        val sw = ceil(w / STRETCH_STEP.toDouble()).toInt() * STRETCH_STEP
        val sh = ceil(h / STRETCH_STEP.toDouble()).toInt() * STRETCH_STEP
        if (sw != w || sh != h) {
            rgb = resizeChannels(rgb, w, h, sw, sh)
            w = sw
            h = sh
        }

        val data = FloatArray(3 * w * h)
        val srcChannels = intArrayOf(2, 1, 0)
        val means = floatArrayOf(0.406f, 0.456f, 0.485f)
        val stds = floatArrayOf(0.225f, 0.224f, 0.229f)
        for (c in 0..2) {
            val srcC = srcChannels[c]
            val base = c * w * h
            for (i in 0 until w * h) {
                val v = rgb[srcC][i] / 255f
                data[base + i] = (v - means[c]) / stds[c]
            }
        }
        return TensorInput(data, w, h)
    }

    private fun argbToChannels(pixels: IntArray, w: Int, h: Int): Array<IntArray> {
        val r = IntArray(w * h)
        val g = IntArray(w * h)
        val b = IntArray(w * h)
        for (i in 0 until w * h) {
            val p = if (i < pixels.size) pixels[i] else 0
            r[i] = (p shr 16) and 0xFF
            g[i] = (p shr 8) and 0xFF
            b[i] = p and 0xFF
        }
        return arrayOf(r, g, b)
    }

    private fun resizeChannels(src: Array<IntArray>, srcW: Int, srcH: Int, dstW: Int, dstH: Int): Array<IntArray> {
        return arrayOf(
            bilinearResizeChannel(src[0], srcW, srcH, dstW, dstH),
            bilinearResizeChannel(src[1], srcW, srcH, dstW, dstH),
            bilinearResizeChannel(src[2], srcW, srcH, dstW, dstH),
        )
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
