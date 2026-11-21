package dev.nkarlens.ocr

import android.graphics.Bitmap
import java.io.Closeable

/**
 * Swappable OCR component. The rest of the app depends only on this interface;
 * [dev.nkarlens.ocr.paddle.PaddleOcrEngine] is the current implementation, and a
 * different recognizer can be swapped in without touching the UI or translation code.
 */
interface OcrEngine : Closeable {
    val name: String

    fun initialize()

    fun recognize(bitmap: Bitmap, config: OcrConfig = OcrConfig()): OcrResult

    fun recognize(bitmap: Bitmap, config: OcrConfig, precomputedBoxes: List<BoundingBox>): OcrResult =
        recognize(bitmap, config)

    fun detectBoxes(bitmap: Bitmap, config: OcrConfig): List<BoundingBox> = emptyList()

    fun probeConfidence(bitmap: Bitmap, box: BoundingBox, rotationDegrees: Int): Float = 0f
}
