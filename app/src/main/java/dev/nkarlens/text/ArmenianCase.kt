package dev.nkarlens.text

/**
 * Detects all-caps Armenian labels (headers, receipt field names) that NMT models
 * mistranslate. Only Armenian letters count; digits and punctuation are ignored.
 */
object ArmenianCase {
    private const val MIN_LETTERS = 3
    private const val MIN_RATIO = 0.70

    /** Uppercase and lowercase Armenian letters (U+0531..U+0586). */
    private val ARMENIAN_LETTERS = 'Ա'..'ֆ'

    fun isAllCaps(text: String): Boolean {
        var armenian = 0
        var upper = 0
        for (ch in text) {
            if (ch !in ARMENIAN_LETTERS) continue
            armenian++
            if (ch.isUpperCase()) upper++
        }
        return armenian >= MIN_LETTERS && upper.toDouble() / armenian >= MIN_RATIO
    }
}
