package dev.nkarlens.ocr

import android.graphics.Bitmap
import java.io.Closeable

/**
 * Swappable OCR component. The rest of the app depends only on this interface;
 * [dev.nkarlens.ocr.paddle.PaddleOcrEngine] is the current implementation, and a
 * different recognizer can be swapped in without touching the UI or translation code.
 */
/** Result of a rotation probe: CTC confidence 0..100 and decoded character count. */
data class OcrProbe(val confidence: Float, val charCount: Int)

interface OcrEngine : Closeable {
    val name: String

    fun initialize()

    fun recognize(bitmap: Bitmap, config: OcrConfig = OcrConfig()): OcrResult

    fun recognize(bitmap: Bitmap, config: OcrConfig, precomputedBoxes: List<BoundingBox>): OcrResult =
        recognize(bitmap, config)

    /**
     * Recognizes [bitmap] and reports progress. The default implementation
     * delegates to [recognize] without events, so engines that do not emit
     * progress still satisfy the contract.
     */
    fun recognize(
        bitmap: Bitmap,
        config: OcrConfig,
        onProgress: (OcrProgress) -> Unit,
    ): OcrResult = recognize(bitmap, config)

    fun detectBoxes(bitmap: Bitmap, config: OcrConfig): List<BoundingBox> = emptyList()

    /**
     * Detection pass returning both boxes and text-component geometry for
     * automatic perspective suggestion. Engines without component data fall
     * back to boxes only.
     */
    fun detectLayout(bitmap: Bitmap, config: OcrConfig): DetectedLayout =
        DetectedLayout(boxes = detectBoxes(bitmap, config), components = emptyList())

    /**
     * Returns the mean recognition confidence for [box] at [rotationDegrees],
     * on the CtcDecoder scale 0..100 (NOT 0..1).
     */
    fun probeConfidence(bitmap: Bitmap, box: BoundingBox, rotationDegrees: Int): Float = 0f

    /**
     * Like [probeConfidence], but also returns how many characters were decoded
     * so orientation scoring can ignore 1-2 letter garbage and weight long lines.
     * Engines that only implement [probeConfidence] report charCount=0 (unknown).
     */
    fun probe(bitmap: Bitmap, box: BoundingBox, rotationDegrees: Int): OcrProbe =
        OcrProbe(probeConfidence(bitmap, box, rotationDegrees), 0)
}
