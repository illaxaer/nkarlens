package dev.nkarlens.lens

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OcrThrottleTest {

    @Test
    fun firstCallAccepted() {
        var now = 1000L
        val throttle = OcrThrottle { now }
        assertTrue(throttle.tryAcquire())
    }

    @Test
    fun withinIntervalRejected() {
        var now = 1000L
        val throttle = OcrThrottle { now }
        assertTrue(throttle.tryAcquire())
        now += 1000
        assertFalse(throttle.tryAcquire())
    }

    @Test
    fun afterIntervalAccepted() {
        var now = 1000L
        val throttle = OcrThrottle { now }
        assertTrue(throttle.tryAcquire())
        now += 5001
        assertTrue(throttle.tryAcquire())
    }
}
