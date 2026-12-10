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

    @Test fun acceptsArmenianDominantText() {
        assertTrue(ArmenianTextFilter.isArmenianDominant("Բարև"))
        assertTrue(ArmenianTextFilter.isArmenianDominant("Գինը 1250 AMD"))
        assertTrue(ArmenianTextFilter.isArmenianDominant("Թեյ"))
        assertTrue(ArmenianTextFilter.isArmenianDominant("Ես"))
        assertTrue(ArmenianTextFilter.isArmenianDominant("Մոխիտո 35 մլ"))
        assertTrue(ArmenianTextFilter.isArmenianDominant("OKY Բրաուզեր"))
    }

    @Test fun rejectsSingleStrayArmenianLetterAmongLatinCyrillic() {
        assertFalse(ArmenianTextFilter.isArmenianDominant("MrеноN2 еevоран ը 07 12 2026 181"))
        assertFalse(ArmenianTextFilter.isArmenianDominant("OKY.AI ը"))
        assertFalse(ArmenianTextFilter.isArmenianDominant("AveR тельEСtiom"))
    }

    @Test fun pureArmenianSingleLetterIsDominant() {
        assertTrue(ArmenianTextFilter.isArmenianDominant("Ա."))
        assertTrue(ArmenianTextFilter.isArmenianDominant("ը"))
    }

    @Test fun hasArmenianWordRejectsStrayLetter() {
        assertTrue(ArmenianTextFilter.hasArmenianWord("Գինը 1250 AMD"))
        assertFalse(ArmenianTextFilter.hasArmenianWord("ը"))
        assertFalse(ArmenianTextFilter.hasArmenianWord("MrеноN2 еevоран ը 07 12 2026 181"))
    }
}
