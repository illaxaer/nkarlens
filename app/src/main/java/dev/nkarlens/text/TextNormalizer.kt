package dev.nkarlens.text

import java.text.Normalizer

/**
 * Normalizes Armenian OCR output before parsing or translating.
 *
 * The normalization is deliberately conservative: it only unifies Unicode forms and the
 * Armenian punctuation marks that Tesseract commonly confuses with ASCII ones. It does not
 * remove digits or change word order.
 */
object TextNormalizer {

    fun normalize(text: String): String {
        var result = Normalizer.normalize(text, Normalizer.Form.NFKC)
        result = result
            .replace('\u0589', ':') // ։
            .replace('\u055D', ',') // ՝
            .replace('\u055C', '!') // ՜
            .replace('\u055E', '?') // ՞
            .replace('\u00A0', ' ')
            .replace("\u200B", "")
            .replace("\u200C", "")
            .replace("\u200D", "")
            .replace("\uFEFF", "")

        result = result.replace(Regex("[\\t\\u000B\\f\\r]+"), " ")
        result = result.replace(Regex(" *\\n *"), "\n")
        result = result.replace(Regex(" +"), " ")
        return result.trim()
    }

    fun normalizeLine(text: String): String =
        normalize(text).replace(Regex("\\s+"), " ").trim()

    /** Collapses a block into one line; NMT works better on a sentence than on hard line breaks. */
    fun toSingleLine(text: String): String =
        normalize(text).replace('\n', ' ').replace(Regex("\\s+"), " ").trim()

    fun forComparison(text: String): String =
        normalizeLine(text).lowercase().replace(Regex("\\s+"), " ")
}
