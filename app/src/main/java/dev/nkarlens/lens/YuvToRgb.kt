package dev.nkarlens.lens

import android.graphics.Bitmap
import androidx.camera.core.ImageProxy

object YuvToRgb {

    fun toBitmap(image: ImageProxy): Bitmap {
        val width = image.width
        val height = image.height
        val yPlane = image.planes[0]
        val uPlane = image.planes[1]
        val vPlane = image.planes[2]

        val yBuffer = yPlane.buffer
        val uBuffer = uPlane.buffer
        val vBuffer = vPlane.buffer
        yBuffer.rewind()
        uBuffer.rewind()
        vBuffer.rewind()

        val yRowStride = yPlane.rowStride
        val uvRowStride = uPlane.rowStride
        val yPixelStride = yPlane.pixelStride
        val uvPixelStride = uPlane.pixelStride

        val pixels = IntArray(width * height)
        var offset = 0
        for (row in 0 until height) {
            for (col in 0 until width) {
                val yIndex = row * yRowStride + col * yPixelStride
                val uvRow = row / 2
                val uvCol = col / 2
                val uvIndex = uvRow * uvRowStride + uvCol * uvPixelStride

                val yVal = yBuffer.get(yIndex).toInt() and 0xFF
                val uVal = uBuffer.get(uvIndex).toInt() and 0xFF
                val vVal = vBuffer.get(uvIndex).toInt() and 0xFF

                val yScaled = yVal - 16
                val uScaled = uVal - 128
                val vScaled = vVal - 128

                var r = (1.164 * yScaled + 1.596 * vScaled).toInt()
                var g = (1.164 * yScaled - 0.392 * uScaled - 0.813 * vScaled).toInt()
                var b = (1.164 * yScaled + 2.017 * uScaled).toInt()
                r = r.coerceIn(0, 255)
                g = g.coerceIn(0, 255)
                b = b.coerceIn(0, 255)

                pixels[offset++] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
            }
        }

        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        bitmap.setPixels(pixels, 0, width, 0, 0, width, height)
        return bitmap
    }
}
