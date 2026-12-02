package dev.nkarlens.spell

/** The conservative correction categories enabled by [SafeNormalizer]. */
enum class Category { EDGE, HOMOGLYPH, SERVICE }

/** One accepted correction inside a normalized text. */
data class Correction(
    val original: String,
    val corrected: String,
    val category: Category,
)

/** Normalized text plus the corrections that were applied to it. */
data class Result(
    val text: String,
    val corrections: List<Correction>,
)

/**
 * Conservative OCR post-processor. It only fixes three classes of errors that
 * the golden corpus proved safe: a dropped leading/trailing letter, look-alike
 * Armenian letters, and typos in a small list of formal/service words.
 *
 * All words are checked against [oracle] and [protected] first, so anything
 * already valid is left alone. Proper nouns, ALL-CAPS tokens, numbers, Latin
 * text and very short tokens are never touched.
 */
class SafeNormalizer(
    private val oracle: WordOracle,
    exclude: Set<String> = emptySet(),
    private val enabled: Set<Category> = Category.values().toSet(),
    private val protected: ProtectedWords? = null,
) {
    private val excluded = exclude.mapTo(HashSet()) { it.lowercase() }

    fun normalize(text: String): Result {
        val lines = text.split('\n')
        val tokensByLine = lines.map { line -> TOKEN.findAll(line).map { it.value }.toList() }
        val corrections = mutableListOf<Correction>()
        val out = StringBuilder(text.length)

        for ((lineIndex, line) in lines.withIndex()) {
            if (lineIndex > 0) out.append('\n')
            var cursor = 0
            val tokens = TOKEN.findAll(line).toList()
            for ((tokenIndex, match) in tokens.withIndex()) {
                out.append(line, cursor, match.range.first)
                cursor = match.range.last + 1

                val token = match.value
                val coreStart = token.indexOfFirst { it.isLetterOrDigit() }
                if (coreStart < 0) {
                    out.append(token)
                    continue
                }
                val coreEnd = token.indexOfLast { it.isLetterOrDigit() }
                val prefix = token.substring(0, coreStart)
                val core = token.substring(coreStart, coreEnd + 1)
                val suffix = token.substring(coreEnd + 1)

                val fixed = fix(core, lineIndex, tokenIndex, tokensByLine)
                if (fixed == null) {
                    out.append(token)
                } else {
                    corrections += Correction(core, fixed.second, fixed.first)
                    out.append(prefix).append(fixed.second).append(suffix)
                }
            }
            out.append(line, cursor, line.length)
        }
        return Result(out.toString(), corrections)
    }

    private fun fix(
        core: String,
        lineIndex: Int,
        tokenIndex: Int,
        tokensByLine: List<List<String>>,
    ): Pair<Category, String>? {
        if (core.isEmpty()) return null
        if (core.any { it.isDigit() }) return null
        if (core.any { it in 'a'..'z' || it in 'A'..'Z' }) return null
        if (isAllCaps(core)) return null
        if (core.first().isUpperCase()) return null
        if (core.length <= 3) return null

        val lower = core.lowercase()
        if (lower in excluded) return null
        if (protected?.contains(lower) == true) return null
        if (oracle.isValid(lower)) return null
        if (isLineFragment(core, lineIndex, tokenIndex, tokensByLine)) return null

        if (Category.EDGE in enabled) {
            edge(lower)?.let { return Category.EDGE to it }
        }
        if (Category.HOMOGLYPH in enabled) {
            homoglyph(lower)?.let { return Category.HOMOGLYPH to it }
        }
        if (Category.SERVICE in enabled) {
            service(lower)?.let { return Category.SERVICE to it }
        }
        return null
    }

    private fun isAllCaps(text: String): Boolean {
        var letters = 0
        for (c in text) {
            if (c.isLetter()) {
                letters++
                if (!c.isUpperCase()) return false
            }
        }
        return letters > 0
    }

    private fun isLineFragment(
        core: String,
        lineIndex: Int,
        tokenIndex: Int,
        tokensByLine: List<List<String>>,
    ): Boolean {
        val tokens = tokensByLine[lineIndex]
        if (tokenIndex == 0 && lineIndex > 0) {
            val previous = coreOf(tokensByLine[lineIndex - 1].lastOrNull())
            if (previous.isNotEmpty() && oracle.isValid((previous + core).lowercase())) return true
        }
        if (tokenIndex == tokens.lastIndex && lineIndex + 1 < tokensByLine.size) {
            val next = coreOf(tokensByLine[lineIndex + 1].firstOrNull())
            if (next.isNotEmpty() && oracle.isValid((core + next).lowercase())) return true
        }
        return false
    }

    private fun coreOf(token: String?): String {
        if (token == null) return ""
        val start = token.indexOfFirst { it.isLetterOrDigit() }
        if (start < 0) return ""
        val end = token.indexOfLast { it.isLetterOrDigit() }
        return token.substring(start, end + 1)
    }

    private fun edge(lower: String): String? {
        bestCandidate(ARMENIAN_LETTERS.map { it + lower })?.let { return it }
        return bestCandidate(ARMENIAN_LETTERS.map { lower + it })
    }

    private fun homoglyph(lower: String): String? {
        val candidates = mutableListOf<String>()
        for ((from, to) in HOMOGLYPHS) {
            var index = lower.indexOf(from)
            while (index >= 0) {
                candidates += lower.substring(0, index) + to + lower.substring(index + 1)
                index = lower.indexOf(from, index + 1)
            }
        }
        return bestCandidate(candidates)
    }

    private fun service(lower: String): String? {
        val matches = SERVICE_WORDS.filter { distanceAtMostOne(lower, it) }
        if (matches.size != 1) return null
        val candidate = matches.single()
        if (candidate in excluded) return null
        if (!oracle.isValid(candidate)) return null
        if (oracle.frequency(candidate) < 1) return null
        return candidate
    }

    private fun bestCandidate(candidates: List<String>): String? {
        var best: String? = null
        var bestFrequency = -1
        var tied = false
        for (candidate in candidates) {
            if (candidate in excluded) continue
            if (!oracle.isValid(candidate)) continue
            val frequency = oracle.frequency(candidate)
            if (frequency < 1) continue
            when {
                frequency > bestFrequency -> {
                    best = candidate
                    bestFrequency = frequency
                    tied = false
                }
                frequency == bestFrequency -> tied = true
            }
        }
        return if (tied) null else best
    }

    /** True when [a] and [b] differ by at most one insertion/deletion/substitution. */
    private fun distanceAtMostOne(a: String, b: String): Boolean {
        if (a == b) return false
        if (kotlin.math.abs(a.length - b.length) > 1) return false
        var i = 0
        var j = 0
        var skipped = false
        while (i < a.length && j < b.length) {
            if (a[i] == b[j]) {
                i++
                j++
                continue
            }
            if (skipped) return false
            skipped = true
            when {
                a.length > b.length -> i++
                a.length < b.length -> j++
                else -> {
                    i++
                    j++
                }
            }
        }
        return skipped || i < a.length || j < b.length
    }

    private companion object {
        val TOKEN = Regex("\\S+")
        const val ARMENIAN_LETTERS = "աբգդեզէըթժիլխծկհձղճմյնշոչպջռսվտրցւփքևօֆ"
        val HOMOGLYPHS = listOf(
            'ճ' to 'ծ',
            'ծ' to 'ճ',
            'զ' to 'գ',
            'գ' to 'զ',
        )
        val SERVICE_WORDS = listOf(
            "շնորհակալություն",
            "հաճախորդ",
            "ընդհանուր",
            "գումար",
            "ապրանք",
            "զեղչ",
            "հարկ",
            "վճարում",
            "անկանխիկ",
            "կանխիկ",
            "մնացորդ",
            "ստացում",
            "վաճառք",
            "գնորդ",
            "օպերատոր",
            "հերթական",
            "չեկ",
            "հաշիվ",
            "արժեք",
            "քանակ",
            "գին",
            "ընդամենը",
            "աղմուկ",
            "տպագրություն",
            "տեղեկատվություն",
            "սպասարկում",
            "երաշխիք",
            "պատասխանատու",
            "կազմակերպություն",
            "հասցե",
            "հեռախոս",
        )
    }
}
