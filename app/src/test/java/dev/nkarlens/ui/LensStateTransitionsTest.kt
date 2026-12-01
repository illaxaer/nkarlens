package dev.nkarlens.ui

import dev.nkarlens.domain.LensState
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LensStateTransitionsTest {
    @Test
    fun liveFrameStartClearsStaleCaptureFlag() {
        val state = LensState(busy = false, isCapture = true, error = "stale")

        val started = state.liveFrameStarted()

        assertTrue(started.busy)
        assertFalse(started.isCapture)
        assertNull(started.error)
    }

    @Test
    fun captureCompletionClearsBusyAndCapture() {
        val state = LensState(busy = true, isCapture = true)

        val finished = state.captureFinished()

        assertFalse(finished.busy)
        assertFalse(finished.isCapture)
    }
}
