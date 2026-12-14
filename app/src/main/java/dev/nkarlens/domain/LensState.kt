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
    /** Number of safe-normalizer corrections that fed this translation. */
    val correctionCount: Int = 0,
)

data class LensState(
    val items: List<LensOverlayItem> = emptyList(),
    val frameWidth: Int = 0,
    val frameHeight: Int = 0,
    val busy: Boolean = false,
    /**
     * True only while a stop-frame capture (processCapturedFrame) is running.
     * Gates the lensStatus banner in MainActivity: the live path also flips
     * busy=true every OCR cycle, and that must not show a «Стоп-кадр» banner.
     */
    val isCapture: Boolean = false,
    val error: StatusText? = null,
    val rotationHint: Boolean = false,
    /** A stop-frame capture produced no translatable blocks; cleared by the next live frame. */
    val noText: Boolean = false,
    val translatingIds: Set<Int> = emptySet(),
    /** Startup progress; null once overlay blocks exist or outside Lens. */
    val stage: LensStage? = null,
)
