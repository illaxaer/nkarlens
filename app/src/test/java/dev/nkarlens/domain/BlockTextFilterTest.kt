package dev.nkarlens.domain

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BlockTextFilterTest {

    @Test
    fun digitsOnly_returnsFalse() {
        assertFalse(BlockTextFilter.hasLetters("300.00"))
    }

    @Test
    fun fractionLike_returnsFalse() {
        assertFalse(BlockTextFilter.hasLetters("10/1126"))
    }

    @Test
    fun dashesOnly_returnsFalse() {
        assertFalse(BlockTextFilter.hasLetters("- - - -"))
    }

    @Test
    fun empty_returnsFalse() {
        assertFalse(BlockTextFilter.hasLetters(""))
    }

    @Test
    fun armenianWithDigits_returnsTrue() {
        assertTrue(BlockTextFilter.hasLetters("Կաթ 0,95լ"))
    }

    @Test
    fun armenianSentenceWithDigits_returnsTrue() {
        assertTrue(BlockTextFilter.hasLetters("Ընդամենը ապրանք՝ 300.00"))
    }

    @Test
    fun latinArmenianMixedWithDigits_returnsTrue() {
        assertTrue(BlockTextFilter.hasLetters("SAՏ KOMITAS 2"))
    }

    @Test
    fun armenianWithTimestamp_returnsTrue() {
        assertTrue(BlockTextFilter.hasLetters("Տպված է-1711-2026 19,48:02"))
    }
}
