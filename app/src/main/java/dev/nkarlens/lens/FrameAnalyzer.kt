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
    private val sharpnessGate: StartupSharpnessGate = StartupSharpnessGate(),
    private val onBlurrySkip: ((Double) -> Unit)? = null,
) : ImageAnalysis.Analyzer {

    @Volatile
    private var captureRequested = false

    /** Forces the next delivered frame through the capture path (full translation). */
    fun requestCapture() {
        captureRequested = true
    }

    /**
     * Runs an injected bitmap through the same startup, change and throttle
     * decisions as a camera frame. Returns true when [onFrame] took ownership;
     * every rejected bitmap is recycled here.
     */
    fun analyzeInjected(bitmap: Bitmap): Boolean {
        val width = bitmap.width
        val height = bitmap.height
        val luma = FrameSharpness.fromBitmap(bitmap)
        val grid = LuminanceGrid.fromLuma(luma, width, height)
        val sharpness = FrameSharpness.score(luma, width, height)
        if (sharpnessGate.shouldSkip(sharpness)) {
            AppLog.i("LENS", "startup sharpness=${"%.1f".format(sharpness)} skip")
            onBlurrySkip?.invoke(sharpness)
            bitmap.recycle()
            return false
        }
        var startupFrame = false
        when (startupGate.decide(hasText())) {
            StartupDecision.SKIP -> {
                bitmap.recycle()
                return false
            }
            StartupDecision.ENTER_NORMAL -> {
                sharpnessGate.reset()
                AppLog.i("LENS", "startup text seen, entering normal gating")
                changeDetector.commit(grid)
                throttle.forceAcquire()
                bitmap.recycle()
                return false
            }
            StartupDecision.OCR_STARTUP -> {
                startupFrame = true
                AppLog.i(
                    "LENS",
                    "startup OCR frame sharpness=${"%.1f".format(sharpness)}",
                )
            }
            StartupDecision.NORMAL -> {
                if (!changeDetector.hasChanged(grid)) {
                    bitmap.recycle()
                    return false
                }
                if (!throttle.tryAcquire()) {
                    bitmap.recycle()
                    return false
                }
            }
        }

        onFrame(bitmap)
        if (!startupFrame) changeDetector.commit(grid)
        return true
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
                        sharpnessGate.reset()
                        AppLog.i("LENS", "startup text seen, entering normal gating")
                        changeDetector.commit(grid)
                        throttle.forceAcquire()
                        return
                    }
                    StartupDecision.OCR_STARTUP -> {
                        val sharpness = FrameSharpness.score(
                            FrameSharpness.fromY(
                                yPlane.buffer,
                                image.width,
                                image.height,
                                yPlane.rowStride,
                                yPlane.pixelStride,
                            ),
                            image.width,
                            image.height,
                        )
                        if (sharpnessGate.shouldSkip(sharpness)) {
                            AppLog.i("LENS", "startup sharpness=${"%.1f".format(sharpness)} skip")
                            onBlurrySkip?.invoke(sharpness)
                            return
                        }
                        startupFrame = true
                        AppLog.i(
                            "LENS",
                            "startup OCR frame sharpness=${"%.1f".format(sharpness)}",
                        )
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