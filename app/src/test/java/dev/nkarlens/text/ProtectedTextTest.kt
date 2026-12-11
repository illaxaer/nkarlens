package dev.nkarlens.text

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProtectedTextTest {

    @Test
    fun protectsAndRestoresNumbersAndCurrency() {
        val source = "Կաթ 850 դրամ"
        val protected = ProtectedText.protect(
            source,
            listOf(TextSpan(4, 7), TextSpan(8, 12)),
        )
        assertEquals("Կաթ [[0]] [[1]]", protected.text)
        assertEquals(2, protected.replacements.size)
        assertEquals(
            "Milk 850 դրամ",
            ProtectedText.restore("Milk [[0]] [[1]]", protected.replacements),
        )
    }

    @Test
    fun restoreFailsWhenPlaceholderIsMissing() {
        val protected = ProtectedText.protect(
            "Կաթ 850 դրամ",
            listOf(TextSpan(4, 7), TextSpan(8, 12)),
        )
        assertNull(ProtectedText.restore("Milk", protected.replacements))
    }

    @Test
    fun restoreNormalizesSpacesInsidePlaceholder() {
        val protected = ProtectedText.protect(
            "Կաթ 850 դրամ",
            listOf(TextSpan(4, 7), TextSpan(8, 12)),
        )
        assertEquals(
            "Milk 850 դրամ",
            ProtectedText.restore("Milk [[ 0 ]] [[ 1 ]]", protected.replacements),
        )
    }

    @Test
    fun restoreAcceptsSingleBracketPlaceholder() {
        val protected = ProtectedText.protect(
            "Կաթ 850",
            listOf(TextSpan(4, 7)),
        )
        assertEquals(
            "Milk 850",
            ProtectedText.restore("Milk [0]", protected.replacements),
        )
    }

    @Test
    fun restoreAcceptsUnclosedOpeningBracket() {
        val protected = ProtectedText.protect(
            "Կաթ 850",
            listOf(TextSpan(4, 7)),
        )
        assertEquals(
            "Milk 850",
            ProtectedText.restore("Milk [[0]", protected.replacements),
        )
    }

    @Test
    fun restoreAcceptsExtraClosingBracket() {
        val protected = ProtectedText.protect(
            "Կաթ 850",
            listOf(TextSpan(4, 7)),
        )
        assertEquals(
            "Milk 850",
            ProtectedText.restore("Milk [0]]", protected.replacements),
        )
    }

    @Test
    fun segmentsKeepProtectedSpansInPlace() {
        val segments = ProtectedText.segments(
            "Կաթ 850 դրամ",
            listOf(TextSpan(4, 7)),
        )
        assertEquals(
            listOf(
                ProtectedText.Segment("Կաթ ", isProtected = false),
                ProtectedText.Segment("850", isProtected = true),
                ProtectedText.Segment(" դրամ", isProtected = false),
            ),
            segments,
        )
    }

    @Test
    fun protectMergesOverlappingSpans() {
        val protected = ProtectedText.protect(
            "19/10/2026 16:56:41",
            listOf(TextSpan(0, 10), TextSpan(5, 15)),
        )
        assertEquals(1, protected.replacements.size)
        assertTrue(protected.text.contains("[[0]]"))
    }

    @Test
    fun emptySpansLeaveSourceUntouched() {
        val source = "Բարեւ"
        val protected = ProtectedText.protect(source, emptyList())
        assertEquals(source, protected.text)
        assertTrue(protected.replacements.isEmpty())
        assertEquals("Привет", ProtectedText.restore(" Привет ", emptyList()))
    }

    @Test
    fun restoresArmenianCurrency() {
        val protected = ProtectedText.protect(
            "12 500 դրամ",
            listOf(TextSpan(0, 6), TextSpan(7, 11)),
        )
        assertEquals(
            "12 500 դրամ",
            ProtectedText.restore("[[0]] [[1]]", protected.replacements),
        )
    }
}
