package dev.nkarlens.domain

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ArmenianTextFilterTest {

    @Test fun acceptsArmenianText() {
        assertTrue(ArmenianTextFilter.hasArmenian("Բարև"))
        assertTrue(ArmenianTextFilter.hasArmenian("OKY Բրաուզեր"))
        assertTrue(ArmenianTextFilter.hasArmenian("և"))
    }

    @Test fun rejectsLatinCyrillicAndDigitsOnly() {
        assertFalse(ArmenianTextFilter.hasArmenian("AveR тельEСtiom"))
        assertFalse(ArmenianTextFilter.hasArmenian("123.45"))
        assertFalse(ArmenianTextFilter.hasArmenian(""))
    }
}
