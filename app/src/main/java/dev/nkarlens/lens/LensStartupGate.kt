package dev.nkarlens.lens

/** What the live Lens analyzer should do with the next frame while starting up. */
enum class StartupDecision {
    /** Retry OCR without the normal change/throttle gates. */
    OCR_STARTUP,

    /** First text appeared: commit this frame and skip its OCR, then enter normal gating. */
    ENTER_NORMAL,

    /** Text has already appeared; use the normal change + 8-second gates. */
    NORMAL,

    /** Startup retry interval has not elapsed yet. */
    SKIP,
}

/**
 * Controls the first seconds of Lens: a blurry or empty first frame must not
 * consume the 8-second OCR throttle and then leave a static scene without text
 * until the luminance changes. While no text is on screen, retry at a short
 * interval; the first successful text switches to normal frame gating.
 */
class LensStartupGate(
    private val retryIntervalMs: Long = 1500,
    private val nowMs: () -> Long = System::currentTimeMillis,
) {
    private var textSeen = false
    private var lastStartupAt: Long? = null

    fun decide(hasText: Boolean): StartupDecision {
        if (textSeen) return StartupDecision.NORMAL
        if (hasText) {
            textSeen = true
            return StartupDecision.ENTER_NORMAL
        }
        val now = nowMs()
        val last = lastStartupAt
        if (last == null || now - last >= retryIntervalMs) {
            lastStartupAt = now
            return StartupDecision.OCR_STARTUP
        }
        return StartupDecision.SKIP
    }
}
