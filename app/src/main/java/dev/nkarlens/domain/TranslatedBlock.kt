package dev.nkarlens.domain

import dev.nkarlens.ocr.BoundingBox

enum class BlockStrategy {
    /** All fields were parsed; the block was rendered without NMT. */
    PARSER_ONLY,

    /** Numbers/dates/phones/currency were protected, the remaining text went through NMT. */
    PROTECT_AND_NMT,

    /** Plain free text translated by NMT. */
    NMT_ONLY,

    /** Proper-noun block: shown in the target language's transliteration script. */
    TRANSLITERATED,

    /** Block is already Latin script (English, digits with Latin letters); shown as-is. */
    PASS_THROUGH,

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
    val isProperNoun: Boolean = false,
    /** Minimum beam used by NMT chunks; 0 when no NMT ran or hybrid beam is off. */
    val beamUsed: Int = 0,
    /** Number of safe-normalizer corrections applied before translation. */
    val correctionCount: Int = 0,
    /** Text after safe normalization; null when nothing was corrected. */
    val correctedText: String? = null,
    /** This block already went through the manual «Точнее» pass. */
    val accuratePass: Boolean = false,
) {
    val lowConfidence: Boolean get() = confidence < LOW_CONFIDENCE

    companion object {
        const val LOW_CONFIDENCE = 50
    }
}
