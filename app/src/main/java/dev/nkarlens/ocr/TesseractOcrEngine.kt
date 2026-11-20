package dev.nkarlens.ocr

import android.graphics.Bitmap
import com.googlecode.tesseract.android.TessBaseAPI
import dev.nkarlens.common.CloseableGate
import java.io.File

/**
 * Tesseract4Android implementation.
 *
 * Words are read through [ResultIterator] so every line carries a bounding box and a confidence,
 * not just plain text. Lines are grouped later by [BlockSegmenter]; Tesseract paragraph ids are
 * not used because they do not match visual paragraphs on receipts.
 */
class TesseractOcrEngine(
    private val dataDir: File,
    private val language: String = TessdataManager.OCR_LANGUAGES,
) : OcrEngine {

    private var api: TessBaseAPI? = null

    // TessBaseAPI is not thread-safe: gate = work vs close, lock = work vs work.
    private val lock = Any()
    private val gate = CloseableGate("OCR engine")

    override val name: String = "Tesseract 5 / $language"

    /** Loads the traineddata early so configuration errors surface before the first photo. */
    override fun initialize() {
        gate.enter { synchronized(lock) { ensureApi() } }
    }

    private fun ensureApi(): TessBaseAPI {
        api?.let { return it }
        val created = TessBaseAPI()
        if (!created.init(dataDir.absolutePath, language)) {
            created.recycle()
            throw IllegalStateException("Tesseract не смог загрузить модель $language")
        }
        api = created
        return created
    }

    override fun recognize(bitmap: Bitmap, config: OcrConfig): OcrResult =
        gate.enter { synchronized(lock) { recognizeLocked(bitmap, config) } }

    private fun recognizeLocked(bitmap: Bitmap, config: OcrConfig): OcrResult {
        val started = System.currentTimeMillis()
        val engine = ensureApi()
        engine.pageSegMode = config.pageSegmentation.toTesseract()
        engine.setVariable("user_defined_dpi", config.userDefinedDpi.toString())
        engine.setImage(bitmap)
        // Tesseract4Android 4.9.0 can expose an empty iterator until recognition is forced.
        engine.utF8Text

        val lines = mutableListOf<OcrLine>()
        var words = mutableListOf<OcrWord>()

        val iterator = engine.resultIterator
        if (iterator != null) {
            try {
                iterator.begin()
                do {
                    val text = iterator.getUTF8Text(TessBaseAPI.PageIteratorLevel.RIL_WORD)
                        ?.trim()
                        .orEmpty()
                    val rect = iterator.getBoundingRect(TessBaseAPI.PageIteratorLevel.RIL_WORD)
                    if (text.isNotEmpty() && rect != null) {
                        val box = BoundingBox(rect.left, rect.top, rect.right, rect.bottom)
                        val confidence = iterator
                            .confidence(TessBaseAPI.PageIteratorLevel.RIL_WORD)
                            .toInt()
                            .coerceIn(0, 100)
                        words += OcrWord(text, confidence, box)
                    }

                    val endOfLine = iterator.isAtFinalElement(
                        TessBaseAPI.PageIteratorLevel.RIL_TEXTLINE,
                        TessBaseAPI.PageIteratorLevel.RIL_WORD,
                    )
                    if (endOfLine && words.isNotEmpty()) {
                        lines += OcrLine.fromWords(words)
                        words = mutableListOf()
                    }
                } while (iterator.next(TessBaseAPI.PageIteratorLevel.RIL_WORD))

                if (words.isNotEmpty()) {
                    lines += OcrLine.fromWords(words)
                }
            } finally {
                iterator.delete()
            }
        }

        engine.clear()
        return OcrResult(
            lines = lines,
            blocks = BlockSegmenter.segment(lines, bitmap.width, bitmap.height),
            engineName = name,
            elapsedMs = System.currentTimeMillis() - started,
            imageWidth = bitmap.width,
            imageHeight = bitmap.height,
        )
    }

    override fun close() {
        gate.close {
            synchronized(lock) {
                api?.recycle()
                api = null
            }
        }
    }

    private fun PageSegmentation.toTesseract(): Int = when (this) {
        PageSegmentation.AUTO -> TessBaseAPI.PageSegMode.PSM_AUTO
        PageSegmentation.SINGLE_COLUMN -> TessBaseAPI.PageSegMode.PSM_SINGLE_COLUMN
        PageSegmentation.SINGLE_BLOCK -> TessBaseAPI.PageSegMode.PSM_SINGLE_BLOCK
        PageSegmentation.SPARSE_TEXT -> TessBaseAPI.PageSegMode.PSM_SPARSE_TEXT
    }
}
