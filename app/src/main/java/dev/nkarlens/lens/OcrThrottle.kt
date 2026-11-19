package dev.nkarlens.lens

/**
 * Gates OCR to at most one run per [minIntervalMs] milliseconds.
 *
 * The clock is injectable via [nowMs], so tests drive time without wall clock.
 * A call is acquired when no previous acquisition exists or at least
 * [minIntervalMs] has elapsed since the last acquired call; an acquired call
 * records the current time. Pure Kotlin, no Android.
 */
class OcrThrottle(
    private val minIntervalMs: Long = 5000,
    private val nowMs: () -> Long = System::currentTimeMillis,
) {

    private var lastAcquiredMs: Long? = null

    fun tryAcquire(): Boolean {
        val now = nowMs()
        val last = lastAcquiredMs
        if (last != null && now - last < minIntervalMs) return false
        lastAcquiredMs = now
        return true
    }

    /** Records an acquisition now, so a manual capture restarts the interval. */
    fun forceAcquire() {
        lastAcquiredMs = nowMs()
    }
}
