package dev.nkarlens.domain

import android.graphics.Bitmap
import dev.nkarlens.ocr.OcrLine
import dev.nkarlens.ocr.OcrWord
import dev.nkarlens.ocr.PageSegmentation
import dev.nkarlens.text.TransliterationTarget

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
    // Experimental: page segmentation mode for field testing. Persisted in SharedPreferences.
    val psmMode: PageSegmentation = PageSegmentation.AUTO,
    // Lens camera mode is active; the list UI is hidden and the preview shown.
    val lensActive: Boolean = false,
    // v1.1 list mode: currently selected word (drives bottom panel).
    val selectedWord: OcrWord? = null,
    // v1.1 list mode: last OCR lines, used for word hit-testing in PhotoBoxView.
    val ocrLines: List<OcrLine> = emptyList(),
    // v1.1 selection panel: transliteration target (ISO ↔ RU). Persisted via ViewModel.
    val selectionTarget: TransliterationTarget = TransliterationTarget.ISO_9985,
)
