package dev.nkarlens.lens

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FrameGatingTest {

    @Test
    fun hasChangedDoesNotCommit() {
        val detector = FrameChangeDetector(0.04)
        val grid = DoubleArray(16 * 12) { 0.5 }
        assertTrue(detector.hasChanged(grid))
        assertTrue(detector.hasChanged(grid))
        detector.commit(grid)
        assertFalse(detector.hasChanged(grid))
    }

    @Test
    fun throttledChangeScenario() {
        var now = 0L
        val detector = FrameChangeDetector(0.04)
        val throttle = OcrThrottle(5000) { now }
        val gridA = DoubleArray(16 * 12) { 0.5 }
        val gridB = gridA.copyOf().apply { this[0] = 0.9 }

        // grid A committed and OCR'd
        assertTrue(detector.hasChanged(gridA))
        detector.commit(gridA)
        assertTrue(throttle.tryAcquire()) // now=0

        now = 1000
        assertTrue(detector.hasChanged(gridB))
        assertFalse(throttle.tryAcquire()) // do not commit

        now = 6000
        assertTrue(detector.hasChanged(gridB))
        assertTrue(throttle.tryAcquire())
        detector.commit(gridB)
        assertFalse(detector.hasChanged(gridB))
    }
}