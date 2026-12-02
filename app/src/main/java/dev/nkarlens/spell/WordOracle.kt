package dev.nkarlens.spell

/** Read-only view of the valid-word assets used by [SafeNormalizer]. */
interface WordOracle {
    /** True when [word] (case-insensitive) is a known valid form. */
    fun isValid(word: String): Boolean

    /** Tetrak frequency for [word], or 0 when it is not in the wordlist. */
    fun frequency(word: String): Int
}
