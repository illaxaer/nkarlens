package dev.nkarlens.ui

import dev.nkarlens.domain.LensState

/**
 * State transition for the start of a live lens frame. The live path does not show the
 * capture banner, so it must clear a capture flag left over from a superseded capture.
 */
internal fun LensState.liveFrameStarted(): LensState =
    copy(busy = true, isCapture = false, error = null)

/** State transition when a capture job finishes, fails, or is cancelled. */
internal fun LensState.captureFinished(): LensState =
    copy(busy = false, isCapture = false)
