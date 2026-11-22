package dev.nkarlens.lens

import android.graphics.Bitmap
import android.graphics.Matrix
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy

class FrameAnalyzer(
    private val onFrame: (Bitmap) -> Boolean,
    private val onCapture: ((Bitmap) -> Unit)? = null,
    private val throttle: OcrThrottle = OcrThrottle(minIntervalMs = 8000),
    private val changeDetector: FrameChangeDetector = FrameChangeDetector(),
) : ImageAnalysis.Analyzer {

    @Volatile
    private var captureRequested = false

    /** Forces the next delivered frame through the capture path (full translation). */
    fun requestCapture() {
        captureRequested = true
    }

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
            val manual = captureRequested
            if (manual) captureRequested = false
            if (!manual && !changeDetector.hasChanged(grid)) return
            if (!manual && !throttle.tryAcquire()) return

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
            if (manual && onCapture != null) {
                // F4: captured frames go through the full-translation path, not the live Lens path.
                onCapture(rotated)
                changeDetector.commit(grid)
                throttle.forceAcquire()
            } else {
                val accepted = onFrame(rotated)
                if (accepted) {
                    changeDetector.commit(grid)
                    if (manual) throttle.forceAcquire()
                }
            }
        } finally {
            image.close()
        }
    }
}