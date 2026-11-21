package dev.nkarlens.domain

/**
 * Pure-text filter used by the photo/List pipeline to drop OCR blocks that
 * contain no letters (digits/punctuation only — e.g. isolated receipt totals
 * like "300.00"). Armenian, Latin and other Unicode letters all count via
 * [Char.isLetter].
 */
object BlockTextFilter {
    fun hasLetters(text: String): Boolean {
        for (c in text) {
            if (c.isLetter()) return true
        }
        return false
    }
}
