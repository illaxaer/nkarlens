package dev.nkarlens.ocr.paddle

import dev.nkarlens.ocr.OcrLine

/**
 * Line-level OCR cleanup applied before block segmentation.
 *
 * The rules are constrained to the text and geometry of recognized lines: no
 * det/rec code, models, or segmentation are involved. Thresholds come from the
 * 25-photo measurement in the postprocessing spec (§5).
 */
object LinePostprocessor {

    /** Measured maximum quantity-fragment width/height ratio plus 25% headroom. */
    private const val R2_NARROW_WIDTH_FACTOR = 2.5

    private val quantityPattern = Regex("\\d{1,2}\\s?\\p{L}")
    private const val R2_MAX_VISIBLE_CHARS = 3

    fun postprocess(lines: List<OcrLine>, imageWidth: Int, imageHeight: Int): List<OcrLine> {
        if (lines.isEmpty()) return lines
        return lines.filterNot(::isQuantityFragment)
    }

    private fun isQuantityFragment(line: OcrLine): Boolean {
        val text = line.text.trim()
        if (text.count { !it.isWhitespace() } > R2_MAX_VISIBLE_CHARS) return false
        if (quantityPattern.matchEntire(text) == null) return false
        val bbox = line.bbox
        if (bbox.height <= 0) return false
        return bbox.width <= R2_NARROW_WIDTH_FACTOR * bbox.height
    }
}
