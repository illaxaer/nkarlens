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
