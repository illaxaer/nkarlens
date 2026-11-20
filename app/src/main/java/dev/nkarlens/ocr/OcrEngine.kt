package dev.nkarlens.ocr

import android.graphics.Bitmap
import java.io.Closeable

/**
 * Swappable OCR component. The rest of the app depends only on this interface, so a future
 * Paddle/Tetrak recognizer can be added without touching the UI or translation code.
 */
interface OcrEngine : Closeable {
    val name: String

    fun initialize()

    fun recognize(bitmap: Bitmap, config: OcrConfig = OcrConfig()): OcrResult
}
