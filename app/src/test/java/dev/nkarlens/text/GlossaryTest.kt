package dev.nkarlens.text

import dev.nkarlens.domain.Language
import org.junit.Assert.assertEquals
import org.junit.Test

class GlossaryTest {

    @Test
    fun labelsAreLocalized() {
        assertEquals("Общая сумма", Glossary.label(ReceiptFieldType.TOTAL, Language.RU))
        assertEquals("Total", Glossary.label(ReceiptFieldType.TOTAL, Language.EN))
        assertEquals("НДС", Glossary.label(ReceiptFieldType.VAT, Language.RU))
    }

    @Test
    fun phraseWinsOverSeparateWords() {
        assertEquals(
            "Кредитная карта",
            Glossary.translatePhrase("Կրեդիտ քարտ", Language.RU),
        )
        assertEquals(
            "Credit card",
            Glossary.translatePhrase("Կրեդիտ քարտ", Language.EN),
        )
    }

    @Test
    fun productAndUnitAreTranslated() {
        assertEquals(
            "Молоко 3.2%, 1 л",
            Glossary.translatePhrase("Կաթ 3.2%, 1 լ", Language.RU),
        )
    }

    @Test
    fun doesNotReplaceInsideWords() {
        assertEquals("կաթնաշոռ", Glossary.translatePhrase("կաթնաշոռ", Language.RU))
    }

    @Test
    fun currencyIsLocalized() {
        assertEquals("драм", Glossary.localizeCurrency("դրամ", Language.RU))
        assertEquals("drams", Glossary.localizeCurrency("դրամ", Language.EN))
        assertEquals("AMD", Glossary.localizeCurrency("AMD", Language.RU))
    }

    @Test
    fun exactTermTranslationWorks() {
        assertEquals("Молоко", Glossary.translateTerm("Կաթ", Language.RU))
        assertEquals("Milk", Glossary.translateTerm("Կաթ", Language.EN))
    }
}
