package dev.nkarlens.lens

import android.graphics.Bitmap
import android.graphics.Matrix
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import dev.nkarlens.BuildConfig
import dev.nkarlens.common.AppLog
import android.os.SystemClock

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
        val debug = BuildConfig.DEBUG
        val startedAt = if (debug) SystemClock.elapsedRealtime() else 0L
        var lumaMs = 0L
        var gridMs = 0L
        var sharpMs = 0L
        var gateMs = 0L
        var changeMs = 0L
        var throttleMs = 0L
        var onFrameMs = 0L
        var outcome = "unknown"
        try {
            val width = bitmap.width
            val height = bitmap.height
            var t = if (debug) SystemClock.elapsedRealtime() else 0L
            val luma = FrameSharpness.fromBitmap(bitmap)
            lumaMs = if (debug) SystemClock.elapsedRealtime() - t else 0L
            t = if (debug) SystemClock.elapsedRealtime() else 0L
            val grid = LuminanceGrid.fromLuma(luma, width, height)
            gridMs = if (debug) SystemClock.elapsedRealtime() - t else 0L
            t = if (debug) SystemClock.elapsedRealtime() else 0L
            val sharpness = FrameSharpness.score(luma, width, height)
            sharpMs = if (debug) SystemClock.elapsedRealtime() - t else 0L
            t = if (debug) SystemClock.elapsedRealtime() else 0L
            val skip = sharpnessGate.shouldSkip(sharpness)
            if (debug) gateMs += SystemClock.elapsedRealtime() - t
            if (skip) {
                outcome = "blurry"
                AppLog.i("LENS", "startup sharpness=${"%.1f".format(sharpness)} skip")
                onBlurrySkip?.invoke(sharpness)
                bitmap.recycle()
                return false
            }
            var startupFrame = false
            t = if (debug) SystemClock.elapsedRealtime() else 0L
            val decision = startupGate.decide(hasText())
            if (debug) gateMs += SystemClock.elapsedRealtime() - t
            when (decision) {
                StartupDecision.SKIP -> {
                    outcome = "startup_skip"
                    bitmap.recycle()
                    return false
                }
                StartupDecision.ENTER_NORMAL -> {
                    outcome = "entered_normal"
                    sharpnessGate.reset()
                    AppLog.i("LENS", "startup text seen, entering normal gating")
                    t = if (debug) SystemClock.elapsedRealtime() else 0L
                    changeDetector.commit(grid)
                    if (debug) changeMs += SystemClock.elapsedRealtime() - t
                    t = if (debug) SystemClock.elapsedRealtime() else 0L
                    throttle.forceAcquire()
                    if (debug) throttleMs += SystemClock.elapsedRealtime() - t
                    bitmap.recycle()
                    return false
                }
                StartupDecision.OCR_STARTUP -> {
                    startupFrame = true
                    outcome = "accepted_startup"
                    AppLog.i(
                        "LENS",
                        "startup OCR frame sharpness=${"%.1f".format(sharpness)}",
                    )
                }
                StartupDecision.NORMAL -> {
                    t = if (debug) SystemClock.elapsedRealtime() else 0L
                    val changed = changeDetector.hasChanged(grid)
                    if (debug) changeMs += SystemClock.elapsedRealtime() - t
                    if (!changed) {
                        outcome = "no_change"
                        bitmap.recycle()
                        return false
                    }
                    t = if (debug) SystemClock.elapsedRealtime() else 0L
                    val acquired = throttle.tryAcquire()
                    if (debug) throttleMs += SystemClock.elapsedRealtime() - t
                    if (!acquired) {
                        outcome = "throttled"
                        bitmap.recycle()
                        return false
                    }
                    outcome = "accepted_normal"
                }
            }

            t = if (debug) SystemClock.elapsedRealtime() else 0L
            onFrame(bitmap)
            onFrameMs = if (debug) SystemClock.elapsedRealtime() - t else 0L
            if (!startupFrame) {
                t = if (debug) SystemClock.elapsedRealtime() else 0L
                changeDetector.commit(grid)
                if (debug) changeMs += SystemClock.elapsedRealtime() - t
            }
            return true
        } finally {
            if (debug) {
                AppLog.i(
                    "OcrPerf",
                    "lensInject outcome=$outcome totalMs=${SystemClock.elapsedRealtime() - startedAt} " +
                        "lumaMs=$lumaMs gridMs=$gridMs sharpMs=$sharpMs gateMs=$gateMs " +
                        "changeMs=$changeMs throttleMs=$throttleMs onFrameMs=$onFrameMs",
                )
            }
        }
    }

    override fun analyze(image: ImageProxy) {
        val debug = BuildConfig.DEBUG
        val startedAt = if (debug) SystemClock.elapsedRealtime() else 0L
        var gridMs = 0L
        var gateMs = 0L
        var changeMs = 0L
        var throttleMs = 0L
        var yuvMs = 0L
        var rotateMs = 0L
        var onFrameMs = 0L
        var outcome = "unknown"
        try {
            try {
                val yPlane = image.planes[0]
                var t = if (debug) SystemClock.elapsedRealtime() else 0L
                val grid = LuminanceGrid.fromY(
                    yPlane.buffer,
                    image.width,
                    image.height,
                    yPlane.rowStride,
                    yPlane.pixelStride,
                )
                gridMs = if (debug) SystemClock.elapsedRealtime() - t else 0L
                val manual = captureRequested
                if (manual) captureRequested = false
                var startupFrame = false
                if (!manual) {
                    t = if (debug) SystemClock.elapsedRealtime() else 0L
                    val decision = startupGate.decide(hasText())
                    if (debug) gateMs += SystemClock.elapsedRealtime() - t
                    when (decision) {
                        StartupDecision.SKIP -> {
                            outcome = "startup_skip"
                            return
                        }
                        StartupDecision.ENTER_NORMAL -> {
                            // Text is already on screen: remember the current scene and
                            // skip this frame so the next OCR waits for a real change.
                            outcome = "entered_normal"
                            sharpnessGate.reset()
                            AppLog.i("LENS", "startup text seen, entering normal gating")
                            t = if (debug) SystemClock.elapsedRealtime() else 0L
                            changeDetector.commit(grid)
                            if (debug) changeMs += SystemClock.elapsedRealtime() - t
                            t = if (debug) SystemClock.elapsedRealtime() else 0L
                            throttle.forceAcquire()
                            if (debug) throttleMs += SystemClock.elapsedRealtime() - t
                            return
                        }
                        StartupDecision.OCR_STARTUP -> {
                            t = if (debug) SystemClock.elapsedRealtime() else 0L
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
                            val skip = sharpnessGate.shouldSkip(sharpness)
                            if (debug) gateMs += SystemClock.elapsedRealtime() - t
                            if (skip) {
                                outcome = "blurry"
                                AppLog.i("LENS", "startup sharpness=${"%.1f".format(sharpness)} skip")
                                onBlurrySkip?.invoke(sharpness)
                                return
                            }
                            startupFrame = true
                            outcome = "accepted_startup"
                            AppLog.i(
                                "LENS",
                                "startup OCR frame sharpness=${"%.1f".format(sharpness)}",
                            )
                        }
                        StartupDecision.NORMAL -> {
                            t = if (debug) SystemClock.elapsedRealtime() else 0L
                            val changed = changeDetector.hasChanged(grid)
                            if (debug) changeMs += SystemClock.elapsedRealtime() - t
                            if (!changed) {
                                outcome = "no_change"
                                return
                            }
                            t = if (debug) SystemClock.elapsedRealtime() else 0L
                            val acquired = throttle.tryAcquire()
                            if (debug) throttleMs += SystemClock.elapsedRealtime() - t
                            if (!acquired) {
                                outcome = "throttled"
                                return
                            }
                            outcome = "accepted_normal"
                        }
                    }
                } else {
                    outcome = "accepted_manual"
                }

                t = if (debug) SystemClock.elapsedRealtime() else 0L
                val bitmap = YuvToRgb.toBitmap(image)
                yuvMs = if (debug) SystemClock.elapsedRealtime() - t else 0L
                t = if (debug) SystemClock.elapsedRealtime() else 0L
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
                rotateMs = if (debug) SystemClock.elapsedRealtime() - t else 0L
                t = if (debug) SystemClock.elapsedRealtime() else 0L
                if (manual && onCapture != null) {
                    // F4: captured frames go through the full-translation path, not the live Lens path.
                    outcome = "accepted_manual_capture"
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
                onFrameMs = if (debug) SystemClock.elapsedRealtime() - t else 0L
            } finally {
                if (debug) {
                    AppLog.i(
                        "OcrPerf",
                        "lensFrame outcome=$outcome totalMs=${SystemClock.elapsedRealtime() - startedAt} " +
                            "gridMs=$gridMs gateMs=$gateMs changeMs=$changeMs throttleMs=$throttleMs " +
                            "yuvMs=$yuvMs rotateMs=$rotateMs onFrameMs=$onFrameMs",
                    )
                }
            }
        } finally {
            image.close()
        }
    }
}
