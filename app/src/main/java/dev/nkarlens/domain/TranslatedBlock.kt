package dev.nkarlens.domain

import dev.nkarlens.ocr.BoundingBox

enum class BlockStrategy {
    /** All fields were parsed; the block was rendered without NMT. */
    PARSER_ONLY,

    /** Numbers/dates/phones/currency were protected, the remaining text went through NMT. */
    PROTECT_AND_NMT,

    /** Plain free text translated by NMT. */
    NMT_ONLY,

    /** No translator was available or translation failed; the original is shown. */
    NO_TRANSLATION,
}

data class TranslatedBlock(
    val id: Int,
    val originalText: String,
    val translation: String,
    val confidence: Int,
    val bbox: BoundingBox,
    val strategy: BlockStrategy,
    val note: String? = null,
    val isExpanded: Boolean = false,
    val isSelected: Boolean = false,
) {
    val lowConfidence: Boolean get() = confidence < LOW_CONFIDENCE

    companion object {
        const val LOW_CONFIDENCE = 50
    }
}
