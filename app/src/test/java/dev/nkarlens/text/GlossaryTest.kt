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

    @Test
    fun receiptLabelsAreTranslated() {
        assertEquals("Адрес", Glossary.translateTerm("Հասցե", Language.RU))
        assertEquals("Address", Glossary.translateTerm("Հասցե", Language.EN))
        assertEquals("Касса", Glossary.translateTerm("Դրամարկղ", Language.RU))
        assertEquals("Кассир", Glossary.translateTerm("Գանձապահ", Language.RU))
        assertEquals("Чек", Glossary.translateTerm("Կտրոն", Language.RU))
        assertEquals("Фискальный номер", Glossary.translateTerm("ՖԻՍԿԱԼ ՀԱՄԱՐ", Language.RU))
        assertEquals("Покупатель", Glossary.translateTerm("Գնորդ", Language.RU))
        assertEquals("Отдел", Glossary.translateTerm("Բաժին", Language.RU))
        assertEquals("ИНН", Glossary.translateTerm("ՀՎՀՀ", Language.RU))
    }

    @Test
    fun receiptFoodItemsAreTranslated() {
        assertEquals("Предоплата", Glossary.translateTerm("Կանխվճ", Language.RU))
        assertEquals("Пельмени", Glossary.translateTerm("Պելմենի", Language.RU))
        assertEquals("Мацун", Glossary.translateTerm("Սածուն", Language.RU))
        assertEquals("Золики", Glossary.translateTerm("Ձողիկներ", Language.RU))
        assertEquals("Хачапури", Glossary.translateTerm("Խաչապուրի", Language.RU))
    }

    @Test
    fun receiptLabelsAreTranslatedInPhrase() {
        assertEquals(
            "Адрес: Վաղարշյան",
            Glossary.translatePhrase("Հասցե: Վաղարշյան", Language.RU),
        )
    }
}
