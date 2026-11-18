package dev.nkarlens.lens

import android.graphics.Bitmap
import android.graphics.Matrix
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy

class FrameAnalyzer(
    private val onFrame: (Bitmap) -> Unit,
    private val throttle: OcrThrottle = OcrThrottle(),
    private val changeDetector: FrameChangeDetector = FrameChangeDetector(),
) : ImageAnalysis.Analyzer {

    override fun analyze(image: ImageProxy) {
        try {
            val bitmap = YuvToRgb.toBitmap(image)
            val rotation = image.imageInfo.rotationDegrees
            val rotated = if (rotation == 0) {
                bitmap
            } else {
                val matrix = Matrix().apply { postRotate(rotation.toFloat()) }
                val result = Bitmap.createBitmap(
                    bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true,
                )
                if (result !== bitmap) bitmap.recycle()
                result
            }

            val grid = buildLuminanceGrid(rotated)
            if (changeDetector.isSignificantlyChanged(grid) && throttle.tryAcquire()) {
                onFrame(rotated)
            } else {
                rotated.recycle()
            }
        } finally {
            image.close()
        }
    }

    private fun buildLuminanceGrid(bitmap: Bitmap): DoubleArray {
        val cols = 16
        val rows = 12
        val grid = DoubleArray(cols * rows)
        val width = bitmap.width
        val height = bitmap.height
        for (cy in 0 until rows) {
            for (cx in 0 until cols) {
                val x0 = cx * width / cols
                val x1 = (cx + 1) * width / cols
                val y0 = cy * height / rows
                val y1 = (cy + 1) * height / rows
                var sum = 0.0
                var count = 0
                for (y in y0 until y1) {
                    for (x in x0 until x1) {
                        val pixel = bitmap.getPixel(x, y)
                        val r = (pixel shr 16) and 0xFF
                        val g = (pixel shr 8) and 0xFF
                        val b = pixel and 0xFF
                        val lum = (0.299 * r + 0.587 * g + 0.114 * b) / 255.0
                        sum += lum
                        count++
                    }
                }
                grid[cy * cols + cx] = if (count > 0) sum / count else 0.0
            }
        }
        return grid
    }
}
