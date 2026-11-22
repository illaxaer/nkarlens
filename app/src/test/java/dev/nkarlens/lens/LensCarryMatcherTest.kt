package dev.nkarlens.lens

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * JVM-pure contract tests for [LensCarryMatcher]. No Android dependencies.
 */
class LensCarryMatcherTest {

    @Test
    fun identicalStringsAreSimilarAndBestKeyIsExact() {
        val text = "ABCDEFabcdefABCDEFabcdef12"
        assertTrue(LensCarryMatcher.isSimilar(text, text))
        val candidates = listOf("foo", text, "bar")
        assertEquals(text, LensCarryMatcher.bestKey(text, candidates))
    }

    @Test
    fun armenianCaseWobbleIsSimilar() {
        // Armenian uppercase AYB (U+0531) and lowercase ayb (U+0561) are different
        // codepoints, so OCR case noise shows up as a single-codepoint substitution
        // against a long line. The matcher is script-agnostic.
        // 26-char string with one uppercase→lowercase substitution →
        // similarity 1 - 1/26 ≈ 0.96 ≥ 0.78.
        val upper = "\u0531BCDEFabcdefABCDEFab"  // Ա (uppercase AYB) at position 0
        val lower = "\u0561BCDEFabcdefABCDEFab"  // delays (lowercase ayb) at position 0
        assertEquals(upper.length, lower.length)
        var diffCount = 0
        for (i in upper.indices) if (upper[i] != lower[i]) diffCount++
        assertEquals("setup: exactly one char differs", 1, diffCount)
        assertTrue(LensCarryMatcher.isSimilar(upper, lower))
    }

    @Test
    fun oneTwoCharSubstitutionOnLongLineIsSimilar() {
        // 30-char string, 2 char substitutions → similarity 1 - 2/30 ≈ 0.933.
        val original = "ABCDEFabcdefABCDEFabcdef12"
        val wobbled = "AXCXEFabcdefABCDEFabcdef12"
        assertTrue(LensCarryMatcher.isSimilar(original, wobbled))
        assertEquals(original, LensCarryMatcher.bestKey(wobbled, listOf(original)))
    }

    @Test
    fun clearlyDifferentTextsAreNotSimilar() {
        val a = "ABCDEFabcdefABCDEFabcdef12"
        val b = "ZZZZZZZZZZZZZZZZZZZZZZZZ"
        assertFalse(LensCarryMatcher.isSimilar(a, b))
        assertEquals(null, LensCarryMatcher.bestKey(a, listOf("other", b)))
    }

    @Test
    fun lengthGuardRejectsShortVsLong() {
        val short = "AB"
        val long = "ABCDEFabcdefABCDEFabcdef12"
        assertFalse(LensCarryMatcher.isSimilar(short, long))
    }

    @Test
    fun emptyCandidatesBestKeyNull() {
        assertNull(LensCarryMatcher.bestKey("anything", emptyList()))
    }

    @Test
    fun emptyStringsAreSimilar() {
        assertTrue(LensCarryMatcher.isSimilar("", ""))
    }

    @Test
    fun thresholdBoundaryJustBelowRejects() {
        // Length 100 strings, hamming distance 23 → similarity 0.77 < 0.78.
        val base = "a".repeat(100)
        val diff = "b".repeat(23) + "a".repeat(77)
        assertFalse(
            "similarity just below threshold must not be similar",
            LensCarryMatcher.isSimilar(base, diff),
        )
        assertNull(
            "bestKey must return null when similarity is below threshold",
            LensCarryMatcher.bestKey(base, listOf(diff)),
        )
    }

    @Test
    fun bestKeepsFirstOnTie() {
        // Two candidates with identical similarity to the query → first wins.
        // Length 10, distance 1 → sim = 0.9 ≥ 0.78.
        val query = "abcdefghij"
        val candA = "abcdefghik"
        val candB = "abcdefghil"
        assertEquals(candA, LensCarryMatcher.bestKey(query, listOf(candA, candB)))
        assertEquals(candB, LensCarryMatcher.bestKey(query, listOf(candB, candA)))
    }

    @Test
    fun levenshteinBasic() {
        assertEquals(0, LensCarryMatcher.levenshtein("abc", "abc"))
        assertEquals(3, LensCarryMatcher.levenshtein("", "abc"))
        assertEquals(3, LensCarryMatcher.levenshtein("abc", ""))
        assertEquals(3, LensCarryMatcher.levenshtein("kitten", "sitting"))
    }
}
