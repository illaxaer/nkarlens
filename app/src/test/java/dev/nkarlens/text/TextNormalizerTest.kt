package dev.nkarlens.text

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TextNormalizerTest {

    @Test
    fun normalizesArmenianPunctuation() {
        assertEquals(
            "Բարեւ, ինչպես եք: Շնորհակալություն!",
            TextNormalizer.normalize("  Բարեւ՝ ինչպես եք։ Շնորհակալություն՜  "),
        )
    }

    @Test
    fun normalizesFullWidthCharacters() {
        assertEquals("123", TextNormalizer.normalize("１２３"))
    }

    @Test
    fun removesZeroWidthCharacters() {
        assertEquals("ԱԲ", TextNormalizer.normalize("Ա\u200BԲ"))
    }

    @Test
    fun collapsesSpacesButKeepsParagraphBreaks() {
        assertEquals("Ա\n\nԲ", TextNormalizer.normalize("  Ա  \n\n  Բ  "))
    }

    @Test
    fun toSingleLineCollapsesNewlines() {
        assertEquals("Ա Բ", TextNormalizer.toSingleLine("Ա\n\nԲ"))
    }

    @Test
    fun forComparisonLowercases() {
        assertEquals("աբ", TextNormalizer.forComparison("  ԱԲ  "))
    }

    @Test
    fun normalizeLineCollapsesAllWhitespace() {
        assertEquals("Ա Բ", TextNormalizer.normalizeLine("Ա \t  Բ"))
    }

    @Test
    fun blankTextStaysBlank() {
        assertTrue(TextNormalizer.normalize("   \n  ").isEmpty())
        assertFalse(TextNormalizer.normalize("Ա").isEmpty())
    }
}
