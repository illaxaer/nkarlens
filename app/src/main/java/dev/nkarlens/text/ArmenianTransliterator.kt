package dev.nkarlens.text

import dev.nkarlens.domain.Language

/**
 * Transliteration targets for [ArmenianTransliterator].
 *
 * - [ISO_9985] follows ISO 9985:1996 (Latin).
 * - [RU_PRACTICAL] follows common Russian transcription practice (Cyrillic).
 * - [LATIN_READABLE] is practical Latin for English readers: no diacritics or
 *   apostrophes (`ts`, `zh`, `kh`, `gh`, ...), suitable for names and signs.
 */
enum class TransliterationTarget {
    ISO_9985,
    RU_PRACTICAL,
    LATIN_READABLE,
}

/**
 * Both target languages transliterate to practical Latin: the user wants the
 * Russian translation card and the Lens T button to show Latin letters, not
 * Cyrillic. RU_PRACTICAL remains available for callers that explicitly ask
 * for a Russian-script rendition.
 */
fun Language.transliterationTarget(): TransliterationTarget = when (this) {
    Language.RU -> TransliterationTarget.LATIN_READABLE
    Language.EN -> TransliterationTarget.LATIN_READABLE
}

/** Readable Latin transliteration is available for both RU and EN targets. */
val Language.supportsTransliteration: Boolean
    get() = true

/**
 * Transliterates Armenian text to Latin (ISO 9985:1996), Cyrillic (common Russian
 * practice), or practical Latin without diacritics for English readers.
 *
 * Rules:
 * - The digraph ու is treated as a single letter (`ow` / `у` / `u`), and և maps to
 *   `ev` / `ев`.
 * - Word-initial Ե becomes `Ye` (Latin targets) and Օ becomes `Yo` (ISO only); the
 *   first character of any uppercase letter's mapping is uppercased (Թ → `T‘`,
 *   Ձ → `Dz`, Ժ → `Zh`).
 * - Ejective consonants (թ, ծ, ց, փ, ք, չ) append U+2018 LEFT SINGLE QUOTATION MARK
 *   in the ISO target, e.g. `t‘`; [TransliterationTarget.LATIN_READABLE] never does.
 * - Word-final ը (the definite article) is omitted in RU and readable Latin.
 * - Non-Armenian characters (digits, punctuation, Latin, `֏`) pass through unchanged.
 */
object ArmenianTransliterator {

    /** ISO 9985:1996 table; ejectives use U+2018 (‘) after the base letter. */
    private val ISO = mapOf(
        'ա' to "a",
        'բ' to "b",
        'գ' to "g",
        'դ' to "d",
        'ե' to "e", // word-initially "ye"
        'զ' to "z",
        'է' to "ē",
        'ը' to "ə",
        'թ' to "t\u2018",
        'ժ' to "ž",
        'ի' to "i",
        'լ' to "l",
        'խ' to "x",
        'ծ' to "ç",
        'կ' to "k",
        'հ' to "h",
        'ձ' to "dz",
        'ղ' to "ġ",
        'ճ' to "č",
        'մ' to "m",
        'յ' to "y",
        'ն' to "n",
        'շ' to "š",
        'ո' to "o",
        'չ' to "č\u2018",
        'պ' to "p",
        'ջ' to "ǰ",
        'ռ' to "ṛ",
        'ս' to "s",
        'վ' to "v",
        'տ' to "t",
        'ր' to "r",
        'ց' to "c\u2018",
        'ւ' to "w",
        'փ' to "p\u2018",
        'ք' to "k\u2018",
        'օ' to "o", // word-initially "yo"
        'ֆ' to "f",
        'և' to "ev",
    )

    /** Common Russian transcription practice. */
    private val RU = mapOf(
        'ա' to "а",
        'բ' to "б",
        'գ' to "г",
        'դ' to "д",
        'ե' to "е", // word-initially "е" (Ереван, not Йереван)
        'զ' to "з",
        'է' to "е",
        'ը' to "ы", // word-finally omitted (definite article)
        'թ' to "т",
        'ժ' to "ж",
        'ի' to "и",
        'լ' to "л",
        'խ' to "х",
        'ծ' to "ц",
        'կ' to "к",
        'հ' to "х",
        'ձ' to "дз",
        'ղ' to "г",
        'ճ' to "ч",
        'մ' to "м",
        'յ' to "й",
        'ն' to "н",
        'շ' to "ш",
        'ո' to "о",
        'չ' to "ч",
        'պ' to "п",
        'ջ' to "дж",
        'ռ' to "р",
        'ս' to "с",
        'վ' to "в",
        'տ' to "т",
        'ր' to "р",
        'ց' to "ц",
        'ւ' to "в",
        'փ' to "п",
        'ք' to "к",
        'օ' to "о",
        'ֆ' to "ф",
        'և' to "ев",
    )

    /** Practical Latin without diacritics or apostrophes, for English readers. */
    private val LATIN = mapOf(
        'ա' to "a",
        'բ' to "b",
        'գ' to "g",
        'դ' to "d",
        'ե' to "e", // word-initially "ye"
        'զ' to "z",
        'է' to "e",
        'ը' to "y", // word-finally omitted (definite article)
        'թ' to "t",
        'ժ' to "zh",
        'ի' to "i",
        'լ' to "l",
        'խ' to "kh",
        'ծ' to "ts",
        'կ' to "k",
        'հ' to "h",
        'ձ' to "dz",
        'ղ' to "gh",
        'ճ' to "ch",
        'մ' to "m",
        'յ' to "y",
        'ն' to "n",
        'շ' to "sh",
        'ո' to "o",
        'չ' to "ch",
        'պ' to "p",
        'ջ' to "j",
        'ռ' to "r",
        'ս' to "s",
        'վ' to "v",
        'տ' to "t",
        'ր' to "r",
        'ց' to "ts",
        'ւ' to "v",
        'փ' to "p",
        'ք' to "k",
        'օ' to "o",
        'ֆ' to "f",
        'և' to "ev",
    )

    /** Word-initial mappings that differ from the in-word form. */
    private val ISO_WORD_INITIAL = mapOf('ե' to "ye", 'օ' to "yo")
    private val LATIN_WORD_INITIAL = mapOf('ե' to "ye")

    fun transliterate(text: String, target: TransliterationTarget = TransliterationTarget.ISO_9985): String {
        if (text.isEmpty()) return text
        val table = when (target) {
            TransliterationTarget.ISO_9985 -> ISO
            TransliterationTarget.RU_PRACTICAL -> RU
            TransliterationTarget.LATIN_READABLE -> LATIN
        }
        val result = StringBuilder(text.length)
        var i = 0
        while (i < text.length) {
            val c = text[i]

            // Digraph ու is a single letter: "ow" (ISO) / "у" (RU).
            if (c == 'ո' || c == 'Ո') {
                val next = text.getOrNull(i + 1)
                if (next == 'ւ' || next == 'Ւ') {
                    val base = when (target) {
                        TransliterationTarget.ISO_9985 -> "ow"
                        TransliterationTarget.RU_PRACTICAL -> "у"
                        TransliterationTarget.LATIN_READABLE -> "u"
                    }
                    result.append(applyCase(base, c))
                    i += 2
                    continue
                }
            }

            val lower = Character.toLowerCase(c)
            val mapping = table[lower]

            if (mapping == null) {
                result.append(c)
                i++
                continue
            }

            val effective = when {
                isWordInitial(text, i) && target == TransliterationTarget.ISO_9985 ->
                    ISO_WORD_INITIAL[lower] ?: mapping
                isWordInitial(text, i) && target == TransliterationTarget.LATIN_READABLE ->
                    LATIN_WORD_INITIAL[lower] ?: mapping
                lower == 'ը' && isWordFinal(text, i) &&
                    target != TransliterationTarget.ISO_9985 -> ""
                else -> mapping
            }

            result.append(applyCase(effective, c))
            i++
        }
        return result.toString()
    }

    /** Word-initial: at the start of the text or preceded by a non-letter. */
    private fun isWordInitial(text: String, index: Int): Boolean =
        index == 0 || !text[index - 1].isLetter()

    /** Word-final: at the end of the text or followed by a non-letter. */
    private fun isWordFinal(text: String, index: Int): Boolean =
        index == text.length - 1 || !text[index + 1].isLetter()

    /**
     * Uppercase source letter → first character of its mapping uppercased
     * (Հ → `H`, Ձ → `Dz`, Թ → `T‘`); lowercase letters map as-is.
     */
    private fun applyCase(mapping: String, source: Char): String {
        if (!Character.isUpperCase(source) || mapping.isEmpty()) return mapping
        val first = mapping.first()
        val upper = Character.toUpperCase(first)
        return if (upper == first) mapping else upper + mapping.substring(1)
    }
}
