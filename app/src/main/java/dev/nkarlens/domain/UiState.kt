package dev.nkarlens.domain

import android.graphics.Bitmap
import dev.nkarlens.ocr.OcrLine

data class UiState(
    val image: Bitmap? = null,
    val blocks: List<TranslatedBlock> = emptyList(),
    val language: Language = Language.RU,
    val status: StatusText? = null,
    val busy: Boolean = false,
    val lowConfidence: Boolean = false,
    val translationAvailable: Boolean = true,
    // DEBUG/UX: model preload is in progress; show a localized status instead
    // of a blank window on cold start.
    val modelsLoading: Boolean = false,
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
    // v1.4 frame editing: the fullscreen editor is active over the current photo.
    val editActive: Boolean = false,
    // Perspective correction sub-mode inside Full (manual + auto quad).
    val alignment: AlignmentState = AlignmentState(),
    // True once the current photo's base bitmap and alignment metadata are committed.
    val alignmentReady: Boolean = false,
    // v1.4: blocks being retranslated after an edit commit («переводится…» cards).
    val translatingIds: Set<Int> = emptySet(),
    // v1.4: the in-flight pass is selective (single-block retry / edit commit),
    // so the status row must not show full-pass «done of total» counts.
    val selectivePass: Boolean = false,
    // Manual «Точнее» pass in flight for this block (button shows «переводится…»).
    val accurateBlockId: Int? = null,
    // Blocks whose card currently shows the readable transliteration instead of
    // the translation (menu action «Транслитерация»).
    val transliteratedIds: Set<Int> = emptySet(),
    // A model pack install (copy + translator reload) is running.
    val installingModel: Boolean = false,
) {
    /** The install action must not open a second picker while the first install runs. */
    val installModelEnabled: Boolean get() = !installingModel
}
