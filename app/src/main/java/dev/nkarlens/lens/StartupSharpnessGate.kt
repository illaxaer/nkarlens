package dev.nkarlens.lens

/**
 * Decides whether a startup frame is too blurry for OCR.
 *
 * The first blurry frame is skipped, but the gate always lets a frame through
 * after [fallbackMs] so a permanently soft camera cannot stall startup.
 */
class StartupSharpnessGate(
    private val threshold: Double = DEFAULT_THRESHOLD,
    private val fallbackMs: Long = 1500,
    private val nowMs: () -> Long = System::currentTimeMillis,
) {
    companion object {
        /** Calibrated on device in the implementation plan; 0 disables the gate. */
        const val DEFAULT_THRESHOLD = 0.0
    }

    private var firstSkipAt: Long? = null

    fun shouldSkip(sharpness: Double): Boolean {
        if (threshold <= 0.0 || sharpness >= threshold) {
            firstSkipAt = null
            return false
        }
        val now = nowMs()
        val first = firstSkipAt
        if (first == null) {
            firstSkipAt = now
            return true
        }
        if (now - first >= fallbackMs) {
            firstSkipAt = null
            return false
        }
        return true
    }

    fun reset() {
        firstSkipAt = null
    }
}
