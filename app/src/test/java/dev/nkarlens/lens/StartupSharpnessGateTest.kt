package dev.nkarlens.lens

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StartupSharpnessGateTest {
    @Test
    fun disabledThresholdNeverSkips() {
        val gate = StartupSharpnessGate(threshold = 0.0)
        assertFalse(gate.shouldSkip(0.0))
    }

    @Test
    fun calibratedDefaultSkipsCameraBlurAndAllowsReadableFrames() {
        val gate = StartupSharpnessGate(nowMs = { 0L })
        assertTrue(gate.shouldSkip(1.4))
        assertFalse(gate.shouldSkip(430.0))
        assertFalse(gate.shouldSkip(1138.0))
    }

    @Test
    fun firstBlurryFrameSkips() {
        val gate = StartupSharpnessGate(threshold = 50.0, nowMs = { 0L })
        assertTrue(gate.shouldSkip(10.0))
    }

    @Test
    fun blurryRetryIsForcedAfterFallback() {
        var now = 0L
        val gate = StartupSharpnessGate(threshold = 50.0, fallbackMs = 1500, nowMs = { now })
        assertTrue(gate.shouldSkip(10.0))
        now = 1000
        assertTrue(gate.shouldSkip(10.0))
        now = 1500
        assertFalse(gate.shouldSkip(10.0))
    }

    @Test
    fun sharpFrameIsAlwaysAllowed() {
        val gate = StartupSharpnessGate(threshold = 50.0, nowMs = { 0L })
        assertFalse(gate.shouldSkip(120.0))
    }
}
