package dev.nkarlens.lens

import android.graphics.Bitmap
import android.graphics.Matrix
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import dev.nkarlens.common.AppLog

class FrameAnalyzer(
    private val onFrame: (Bitmap) -> Boolean,
    private val onCapture: ((Bitmap) -> Unit)? = null,
    private val throttle: OcrThrottle = OcrThrottle(minIntervalMs = 8000),
    private val changeDetector: FrameChangeDetector = FrameChangeDetector(),
    private val hasText: () -> Boolean = { false },
    private val startupGate: LensStartupGate = LensStartupGate(),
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
            var startupFrame = false
            if (!manual) {
                when (startupGate.decide(hasText())) {
                    StartupDecision.SKIP -> return
                    StartupDecision.ENTER_NORMAL -> {
                        // Text is already on screen: remember the current scene and
                        // skip this frame so the next OCR waits for a real change.
                        AppLog.i("LENS", "startup text seen, entering normal gating")
                        changeDetector.commit(grid)
                        throttle.forceAcquire()
                        return
                    }
                    StartupDecision.OCR_STARTUP -> {
                        startupFrame = true
                        AppLog.i("LENS", "startup OCR frame")
                    }
                    StartupDecision.NORMAL -> {
                        if (!changeDetector.hasChanged(grid)) return
                        if (!throttle.tryAcquire()) return
                    }
                }
            }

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
                if (accepted && !startupFrame) {
                    // Startup retries stay uncommitted so a failed/empty OCR does
                    // not stop the short-interval retry loop.
                    changeDetector.commit(grid)
                    if (manual) throttle.forceAcquire()
                }
            }
        } finally {
            image.close()
        }
    }
}