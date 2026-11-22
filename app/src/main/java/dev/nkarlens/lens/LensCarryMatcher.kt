package dev.nkarlens.lens

/**
 * Fuzzy matcher for carrying translations across OCR frame wobble.
 *
 * Live camera rebuilds the overlay every few seconds; small hand/focus/lighting
 * wobble changes the recognized text by a few characters (case, one substitution,
 * one deletion). [isSimilar] decides whether two single-line normalized texts
 * are the same content at OCR-wobble level; [bestKey] finds the matching carry
 * key for a fresh text (exact first, then fuzzy).
 *
 * Pure Kotlin, no Android. Uses plain DP Levenshtein — strings are single-line
 * (≤ ~600 chars), so O(n·m) is fine.
 */
object LensCarryMatcher {

    /** Minimum similarity (1 - dist/maxLen) to consider two texts the same content. */
    const val SIMILARITY_MIN: Float = 0.78f

    /** Length ratio below this → reject (short-vs-long false hit guard). */
    const val LEN_RATIO_MIN: Float = 0.8f

    /** Length ratio above this → reject. */
    const val LEN_RATIO_MAX: Float = 1.25f

    /**
     * True if [a] and [b] are the same content with OCR-level wobble.
     * Both texts are expected to be single-line already normalized
     * (caller uses [dev.nkarlens.text.TextNormalizer.toSingleLine]).
     *
     * Contract:
     *  - both empty → true;
     *  - length ratio outside [LEN_RATIO_MIN, LEN_RATIO_MAX] → false;
     *  - otherwise similarity ≥ [SIMILARITY_MIN].
     */
    fun isSimilar(a: String, b: String): Boolean {
        if (a == b) return true
        val la = a.length
        val lb = b.length
        if (la == 0 && lb == 0) return true
        if (la == 0 || lb == 0) return false
        val minLen = minOf(la, lb)
        val maxLen = maxOf(la, lb)
        val ratio = minLen.toFloat() / maxLen.toFloat()
        if (ratio < LEN_RATIO_MIN) return false
        val dist = levenshtein(a, b)
        val similarity = 1f - dist.toFloat() / maxLen.toFloat()
        return similarity >= SIMILARITY_MIN
    }

    /**
     * Best matching key in [candidates] for [text]: exact match wins immediately,
     * else the candidate with the highest similarity ≥ [SIMILARITY_MIN] (with
     * length guard). Ties → first best. Null when no candidate matches.
     */
    fun bestKey(text: String, candidates: Collection<String>): String? {
        if (candidates.isEmpty()) return null
        if (text in candidates) return text
        var best: String? = null
        var bestSim = Float.NEGATIVE_INFINITY
        val tLen = text.length
        for (candidate in candidates) {
            val cLen = candidate.length
            if (tLen == 0 && cLen == 0) return candidate
            if (tLen == 0 || cLen == 0) continue
            val minLen = minOf(tLen, cLen)
            val maxLen = maxOf(tLen, cLen)
            val ratio = minLen.toFloat() / maxLen.toFloat()
            if (ratio < LEN_RATIO_MIN) continue
            val dist = levenshtein(text, candidate)
            val sim = 1f - dist.toFloat() / maxLen.toFloat()
            if (sim < SIMILARITY_MIN) continue
            if (sim > bestSim) {
                bestSim = sim
                best = candidate
            }
        }
        return best
    }

    /** Standard DP Levenshtein distance. O(n·m) time, O(min(n,m)) space. */
    internal fun levenshtein(a: String, b: String): Int {
        val la = a.length
        val lb = b.length
        if (la == 0) return lb
        if (lb == 0) return la
        // Keep the shorter string on the inner loop for smaller working row.
        val s = if (la <= lb) a else b
        val t = if (la <= lb) b else a
        val ls = s.length
        val lt = t.length
        val prev = IntArray(ls + 1) { it }
        val curr = IntArray(ls + 1)
        for (j in 1..lt) {
            curr[0] = j
            val tc = t[j - 1]
            for (i in 1..ls) {
                val cost = if (s[i - 1] == tc) 0 else 1
                curr[i] = minOf(
                    curr[i - 1] + 1,      // insert
                    prev[i] + 1,          // delete
                    prev[i - 1] + cost,   // substitute
                )
            }
            for (i in 0..ls) prev[i] = curr[i]
        }
        return prev[ls]
    }
}
