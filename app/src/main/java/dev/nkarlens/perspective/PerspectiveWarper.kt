package dev.nkarlens.perspective

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Android Bitmap adapters for perspective detection and rectification. */
object PerspectiveWarper {

    const val WORK_SIDE = 1000

    /** Downscales to ~1000px and builds the pure-JVM [GradientMap] used for edge snapping. */
    fun buildGradientMap(bitmap: Bitmap, workSide: Int = WORK_SIDE): GradientMap? {
        val w0 = bitmap.width
        val h0 = bitmap.height
        if (w0 <= 0 || h0 <= 0) return null
        val scale = min(1.0, workSide.toDouble() / max(w0, h0))
        val ww = max(1, (w0 * scale).roundToInt())
        val wh = max(1, (h0 * scale).roundToInt())
        val small = if (scale < 1.0) {
            Bitmap.createScaledBitmap(bitmap, ww, wh, true)
        } else {
            bitmap
        }
        try {
            val pixels = IntArray(ww * wh)
            small.getPixels(pixels, 0, ww, 0, 0, ww, wh)
            val lum = FloatArray(ww * wh) { i ->
                val c = pixels[i]
                val r = (c shr 16) and 0xFF
                val g = (c shr 8) and 0xFF
                val b = c and 0xFF
                0.299f * r + 0.587f * g + 0.114f * b
            }
            return GradientMap.fromLuminance(lum, ww, wh, scale)
        } finally {
            if (small !== bitmap) small.recycle()
        }
    }

    /**
     * Warps the source [quad] to an upright rectangle using Android's 4-point
     * homography (Matrix.setPolyToPoly). Output long side is capped at [maxLongSide].
     */
    fun rectify(
        bitmap: Bitmap,
        quad: List<Pt>,
        maxLongSide: Int = RectifyMath.DEFAULT_MAX_LONG_SIDE,
    ): Bitmap {
        require(quad.size == 4)
        val ordered = QuadMath.orderQuad(quad)
        val size = RectifyMath.outputSize(ordered, maxLongSide)
        val src = FloatArray(8)
        for (i in 0 until 4) {
            src[i * 2] = ordered[i].x.toFloat()
            src[i * 2 + 1] = ordered[i].y.toFloat()
        }
        val w = size.width.toFloat()
        val h = size.height.toFloat()
        val dst = floatArrayOf(0f, 0f, w, 0f, w, h, 0f, h)
        val matrix = Matrix()
        check(matrix.setPolyToPoly(src, 0, dst, 0, 4)) { "Degenerate perspective quad" }
        val out = Bitmap.createBitmap(size.width, size.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        canvas.drawBitmap(bitmap, matrix, paint)
        return out
    }
}
