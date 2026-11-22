package dev.nkarlens.domain

import android.graphics.Bitmap
import dev.nkarlens.ocr.OcrLine

data class UiState(
    val image: Bitmap? = null,
    val blocks: List<TranslatedBlock> = emptyList(),
    val language: Language = Language.RU,
    val status: String = "",
    val busy: Boolean = false,
    val lowConfidence: Boolean = false,
    val translationAvailable: Boolean = true,
    val ocrEngine: String? = null,
    val ocrMs: Long = 0,
    val translateMs: Long = 0,
    val error: String? = null,
    // Lens camera mode is active; the list UI is hidden and the preview shown.
    val lensActive: Boolean = false,
    // v1.1 list mode: last OCR lines.
    val ocrLines: List<OcrLine> = emptyList(),
    // Rotation applied to the loaded photo before display+OCR (0/90/180/270).
    val rotationDegrees: Int = 0,
)
