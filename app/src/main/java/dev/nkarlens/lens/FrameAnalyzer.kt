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
            val yPlane = image.planes[0]
            val grid = LuminanceGrid.fromY(
                yPlane.buffer,
                image.width,
                image.height,
                yPlane.rowStride,
                yPlane.pixelStride,
            )
            if (!changeDetector.hasChanged(grid)) return
            if (!throttle.tryAcquire()) return
            changeDetector.commit(grid)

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
            onFrame(rotated)
        } finally {
            image.close()
        }
    }
}