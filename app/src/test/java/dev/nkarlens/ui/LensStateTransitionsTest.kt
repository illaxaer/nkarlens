package dev.nkarlens.ui

import dev.nkarlens.R
import dev.nkarlens.domain.LensStage
import dev.nkarlens.domain.LensState
import dev.nkarlens.domain.StatusText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LensStateTransitionsTest {
    @Test
    fun liveFrameStartClearsStaleCaptureFlag() {
        val state = LensState(
            busy = false,
            isCapture = true,
            error = StatusText(R.string.lens_camera_error),
        )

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

    @Test
    fun liveFrameStartClearsNoTextMessage() {
        val state = LensState(noText = true)

        val started = state.liveFrameStarted()

        assertFalse(started.noText)
    }

    @Test
    fun emptyCaptureShowsNoTextAndClearsBusy() {
        val state = LensState(busy = true, isCapture = true)

        val empty = state.captureEmpty(rotationHint = true)

        assertTrue(empty.noText)
        assertTrue(empty.rotationHint)
        assertFalse(empty.busy)
        assertFalse(empty.isCapture)
    }

    @Test
    fun shutterStaysEnabledOnFrozenCaptureEvenWhenBusy() {
        val state = LensState(busy = true, isCapture = true)

        assertTrue(state.shutterEnabled(frozen = true))
        assertFalse(state.shutterEnabled(frozen = false))
    }

    @Test
    fun shutterIsEnabledDuringLiveRecognition() {
        val state = LensState(busy = true, isCapture = false)

        assertTrue(state.shutterEnabled(frozen = false))
    }

    @Test
    fun liveFrameStartKeepsStage() {
        val state = LensState(stage = LensStage.SEARCHING, busy = false)

        assertEquals(LensStage.SEARCHING, state.liveFrameStarted().stage)
    }
}
