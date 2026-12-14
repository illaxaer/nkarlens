package dev.nkarlens.ui

import dev.nkarlens.domain.ArmenianTextFilter
import dev.nkarlens.domain.LensStage
import dev.nkarlens.ocr.OcrProgress

/**
 * Advances the startup stage monotonically from OCR progress events.
 *
 * Once overlay items exist the startup status is gone, so progress clears the
 * stage instead of reviving it. A stale event can never move the stage back.
 */
internal fun nextLensStage(
    current: LensStage?,
    progress: OcrProgress,
    itemsPresent: Boolean,
): LensStage? {
    if (itemsPresent) return null
    val candidate = when (progress) {
        is OcrProgress.Detected ->
            if (progress.boxes > 0) LensStage.TEXT_FOUND else null
        is OcrProgress.LineRecognized ->
            if (ArmenianTextFilter.hasArmenian(progress.text)) {
                LensStage.ARMENIAN_FOUND
            } else {
                null
            }
    } ?: return current
    return if (current == null || candidate.ordinal > current.ordinal) candidate else current
}

/**
 * Reconciles the stage after an OCR pass produced no blocks.
 *
 * Progress events may have promoted the stage while the frame was still being
 * recognized; leaving it there would show “text found” with no overlay. With
 * no previous overlay, return to the searching state so the next frame starts
 * honestly. A retained overlay keeps its existing stage (hidden by the UI).
 */
internal fun stageAfterEmptyOcr(current: LensStage?, itemsPresent: Boolean): LensStage? =
    if (itemsPresent) current else LensStage.SEARCHING
