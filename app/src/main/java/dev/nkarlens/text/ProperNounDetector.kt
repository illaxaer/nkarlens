package dev.nkarlens.text

/**
 * Detects Armenian proper nouns in an OCR block text before translation.
 *
 * Rules:
 * 1. Any whitespace token matching a [knownNames] entry (case-insensitive) marks the block.
 *    The Armenian genitive form (`name` + `ի`, e.g. `Գագիկի` from `Գագիկ`) counts as a match.
 * 2. Fallback heuristic: a non-sentence-initial token that does not begin with a known
 *    name, starts with an uppercase Armenian letter, contains a lowercase letter (so
 *    ALL-CAPS signage is not mistaken for a name) and has length >= 2. Heuristic
 *    candidates must be a minority of the block's alphabetic tokens, so title-case
 *    phrases (e.g. a menu line) do not flag the whole block. Blocks containing digits
 *    (prices, order numbers, codes) never trigger the heuristic.
 * 3. Sentence-initial tokens never trigger the heuristic — Armenian capitalizes the first
 *    word of every sentence, so without this exclusion almost every first word would be
 *    treated as a proper noun and stop being translated.
 *
 * Sentence boundaries: `.`, `!`, `?` and the Armenian full stop `։` followed by whitespace,
 * plus the start of any line (`OcrBlock.text` joins lines with `\n`, so the first word of a
 * line is sentence-initial too). Line-initial proper nouns are still caught by rule 1.
 */
class ProperNounDetector(
    private val knownNames: Set<String> = ProperNounDetector.DEFAULT_NAMES,
) {

    fun isProperNoun(blockText: String): Boolean {
        val matches = TOKEN.findAll(blockText).toList()
        if (matches.isEmpty()) return false
        val tokens = matches.map { it.value }

        // Rule 1: known-name match applies to any token, including sentence-initial ones.
        if (tokens.any { matchesKnownName(it) }) return true

        // Rule 2: heuristic on non-sentence-initial tokens only. All-caps tokens
        // (signage, receipts) and title-case phrases are not names: require the
        // candidates to be a minority of the block's alphabetic tokens.
        val candidates = tokens.indices.count { index ->
            val token = tokens[index]
            !isSentenceInitial(blockText, matches, index) &&
                !isKnownNameForm(token) &&
                isHeuristicCandidate(token)
        }
        if (candidates == 0) return false
        // Receipt/menu/sign lines with prices, order numbers or codes are not names;
        // transliterating them would replace a readable translation with Latin gibberish.
        if (blockText.any { it.isDigit() }) return false
        val alphabetic = tokens.count { token -> token.any { it in ARMENIAN_LETTERS } }
        return candidates * 2 < alphabetic
    }

    private fun matchesKnownName(token: String): Boolean =
        knownNames.any { name ->
            token.equals(name, ignoreCase = true) ||
                token.equals(name + GENITIVE_SUFFIX, ignoreCase = true)
        }

    /** The token is a known name itself or its inflected form (`Երևանում` from `Երևան`). */
    private fun isKnownNameForm(token: String): Boolean =
        knownNames.any { token.startsWith(it, ignoreCase = true) }

    private fun isHeuristicCandidate(token: String): Boolean =
        token.length >= MIN_HEURISTIC_LENGTH &&
            token.first() in ARMENIAN_UPPERCASE &&
            token.any { it in ARMENIAN_LOWERCASE } &&
            token !in POLITE_FORMS

    /**
     * Sentence-initial: the first token, a token whose predecessor ends with a sentence
     * boundary, or the first token of a line (the separator contains `\n`).
     */
    private fun isSentenceInitial(
        blockText: String,
        matches: List<MatchResult>,
        index: Int,
    ): Boolean =
        index == 0 ||
            matches[index - 1].value.last() in SENTENCE_BOUNDARIES ||
            blockText.subSequence(
                matches[index - 1].range.last + 1,
                matches[index].range.first,
            ).contains('\n')

    companion object {
        /** Armenian genitive suffix: `Գագիկ` -> `Գագիկի`. */
        private const val GENITIVE_SUFFIX = "ի"

        private const val MIN_HEURISTIC_LENGTH = 2

        /**
         * Capitalized in running text for politeness (formal address), not because they are
         * names. Transliterating a whole block because of them would be wrong.
         */
        private val POLITE_FORMS = setOf("Ձեզ", "Ձեր", "Դուք", "Ձեզնից", "Ձեզանից")

        /** `. ! ? ։` — a boundary ends a sentence when followed by whitespace. */
        private val SENTENCE_BOUNDARIES = charArrayOf('.', '!', '?', '։')

        /** Uppercase Armenian letters Ա..Ֆ. */
        private val ARMENIAN_UPPERCASE = 'Ա'..'Ֆ'

        /** Lowercase Armenian letters ա..ֆ. */
        private val ARMENIAN_LOWERCASE = 'ա'..'ֆ'

        private val ARMENIAN_LETTERS = 'Ա'..'ֆ'

        /** Non-whitespace token runs, tracked with positions for sentence-initial detection. */
        private val TOKEN = Regex("\\S+")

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
