package dev.nkarlens.text

/**
 * Detects Armenian proper nouns in an OCR block text before translation.
 *
 * Rules:
 * 1. Any whitespace token matching a [knownNames] entry (case-insensitive) marks the block.
 *    The Armenian genitive form (`name` + `ի`, e.g. `Գագիկի` from `Գագիկ`) counts as a match.
 * 2. Fallback heuristic: a token that is not sentence-initial, does not begin with a known
 *    name (so inflected forms like `Երևանում` are not double-flagged), starts with an
 *    uppercase Armenian letter and has length >= 2 marks the block.
 * 3. Sentence-initial tokens never trigger the heuristic — Armenian capitalizes the first
 *    word of every sentence, so without this exclusion almost every first word would be
 *    treated as a proper noun and stop being translated.
 *
 * Sentence boundaries: `.`, `!`, `?` and the Armenian full stop `։` followed by whitespace.
 */
class ProperNounDetector(
    private val knownNames: Set<String> = ProperNounDetector.DEFAULT_NAMES,
) {

    fun isProperNoun(blockText: String): Boolean {
        val tokens = blockText.trim().split(WHITESPACE).filter { it.isNotEmpty() }
        if (tokens.isEmpty()) return false

        // Rule 1: known-name match applies to any token, including sentence-initial ones.
        if (tokens.any { matchesKnownName(it) }) return true

        // Rule 2: heuristic on non-sentence-initial tokens only.
        for ((index, token) in tokens.withIndex()) {
            if (isSentenceInitial(tokens, index)) continue
            if (isKnownNameForm(token)) continue
            if (isUppercaseArmenianToken(token)) return true
        }
        return false
    }

    private fun matchesKnownName(token: String): Boolean =
        knownNames.any { name ->
            token.equals(name, ignoreCase = true) ||
                token.equals(name + GENITIVE_SUFFIX, ignoreCase = true)
        }

    /** The token is a known name itself or its inflected form (`Երևանում` from `Երևան`). */
    private fun isKnownNameForm(token: String): Boolean =
        knownNames.any { token.startsWith(it, ignoreCase = true) }

    private fun isUppercaseArmenianToken(token: String): Boolean =
        token.length >= MIN_HEURISTIC_LENGTH && token.first() in ARMENIAN_UPPERCASE

    private fun isSentenceInitial(tokens: List<String>, index: Int): Boolean =
        index == 0 || tokens[index - 1].last() in SENTENCE_BOUNDARIES

    companion object {
        /** Armenian genitive suffix: `Գագիկ` -> `Գագիկի`. */
        private const val GENITIVE_SUFFIX = "ի"

        private const val MIN_HEURISTIC_LENGTH = 2

        /** `. ! ? ։` — a boundary ends a sentence when followed by whitespace. */
        private val SENTENCE_BOUNDARIES = charArrayOf('.', '!', '?', '։')

        /** Uppercase Armenian letters Ա..Ֆ. */
        private val ARMENIAN_UPPERCASE = 'Ա'..'Ֆ'

        private val WHITESPACE = Regex("\\s+")

        /** Small built-in set of common Armenian proper nouns. */
        val DEFAULT_NAMES: Set<String> = setOf(
            "Երևան",
            "Հայաստան",
            "Գյումրի",
            "Վանաձոր",
            "Գագիկ",
            "Արմեն",
            "Անի",
            "Սևան",
        )
    }
}
