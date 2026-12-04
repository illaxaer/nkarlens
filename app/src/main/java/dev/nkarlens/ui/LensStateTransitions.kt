package dev.nkarlens.ui

import dev.nkarlens.domain.LensState

/**
 * State transition for the start of a live lens frame. The live path does not show the
 * capture banner, so it must clear a capture flag left over from a superseded capture.
 */
internal fun LensState.liveFrameStarted(): LensState =
    copy(busy = true, isCapture = false, error = null, noText = false)

/** State transition when a capture job finishes, fails, or is cancelled. */
internal fun LensState.captureFinished(): LensState =
    copy(busy = false, isCapture = false)

/** State transition when a capture found no translatable blocks. */
internal fun LensState.captureEmpty(rotationHint: Boolean): LensState =
    copy(
        busy = false,
        isCapture = false,
        rotationHint = rotationHint,
        noText = true,
    )

/**
 * The shutter is a cancel/return control while a frozen capture is on screen,
 * so it must stay enabled even though that capture is still recognizing.
 */
internal fun LensState.shutterEnabled(frozen: Boolean): Boolean =
    frozen || !(busy && isCapture)
