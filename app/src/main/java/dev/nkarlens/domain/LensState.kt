package dev.nkarlens.domain

import dev.nkarlens.ocr.BoundingBox
import dev.nkarlens.ocr.OcrWord

data class LensOverlayItem(
    val id: Int,
    val bbox: BoundingBox,
    val words: List<OcrWord>,
    val originalText: String,
    val translatedText: String,
    val strategy: BlockStrategy,
    val isProperNoun: Boolean,
)

data class LensState(
    val items: List<LensOverlayItem> = emptyList(),
    val frameWidth: Int = 0,
    val frameHeight: Int = 0,
    val busy: Boolean = false,
    val error: String? = null,
    val rotationHint: Boolean = false,
    val translatingIds: Set<Int> = emptySet(),
)
