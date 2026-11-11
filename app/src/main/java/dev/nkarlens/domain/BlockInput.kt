package dev.nkarlens.domain

import dev.nkarlens.ocr.BoundingBox

/**
 * The editable source of one translation block.
 *
 * [id] is stable for the lifetime of one photo; [bbox] points at the OCR geometry so the
 * photo overlay can still highlight a block after its text has been edited.
 */
data class BlockInput(
    val id: Int,
    val text: String,
    val confidence: Int,
    val bbox: BoundingBox,
)
