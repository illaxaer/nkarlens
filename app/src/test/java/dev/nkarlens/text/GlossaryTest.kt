package dev.nkarlens.text

import dev.nkarlens.domain.Language
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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
    fun officialHeadingsAreTranslated() {
        assertEquals("ОБРАЗЕЦ ФОРМЫ", Glossary.translateTerm("ՕՐԻՆԱԿԵԼԻ ՁԵՎ", Language.RU))
        assertEquals("SAMPLE FORM", Glossary.translateTerm("ՕՐԻՆԱԿԵԼԻ ՁԵՎ", Language.EN))
        assertEquals("ИНН", Glossary.translateTerm("ՀՎԱՀ", Language.RU))
        assertEquals("TIN", Glossary.translateTerm("ՀՎԱՀ", Language.EN))
    }

    @Test
    fun currencyExchangeReceiptTermsAreTranslated() {
        assertEquals(
            "Квитанция о покупке и продаже валюты",
            Glossary.translateTerm(
                "ԱՐՏԱՐԺՈՒՅԹԻ ԱՌՔ ՈՒ ՎԱՃԱՌՔԻ ՎԵՐԱԲԵՐՅԱԼ ԱՆԴՈՐՐԱԳԻՐ",
                Language.RU,
            ),
        )
        assertEquals(
            "Currency exchange receipt",
            Glossary.translateTerm(
                "ԱՐՏԱՐԺՈՒՅԹԻ ԱՌՔ ՈՒ ՎԱՃԱՌՔԻ ՎԵՐԱԲԵՐՅԱԼ ԱՆԴՈՐՐԱԳԻՐ",
                Language.EN,
            ),
        )
        assertEquals("Обменный пункт", Glossary.translateTerm("Փոխանակման կետ", Language.RU))
        assertEquals("Exchange office", Glossary.translateTerm("Փոխանակման կետ", Language.EN))
        assertEquals("Лицензия", Glossary.translateTerm("Արտոնագիր", Language.RU))
        assertEquals("Клиент", Glossary.translateTerm("Հաճախորդ", Language.RU))
        assertEquals("Документ", Glossary.translateTerm("Փաստաթուղթ", Language.RU))
        assertEquals(
            "Детали сделки",
            Glossary.translateTerm("Գործարքի մանրամասնություններ", Language.RU),
        )
        assertEquals("Тип сделки", Glossary.translateTerm("Գործարքի տեսակը", Language.RU))
        assertEquals("Обменный курс", Glossary.translateTerm("Փոխանակման փոխարժեք", Language.RU))
        assertEquals("Приход", Glossary.translateTerm("Մուտք", Language.RU))
        assertEquals("Расход", Glossary.translateTerm("Ելք", Language.RU))
        assertEquals("доллар США", Glossary.translateTerm("ԱՄՆ դոլար", Language.RU))
        assertEquals("тысяча", Glossary.translateTerm("հազար", Language.RU))
        assertEquals("Номер", Glossary.translateTerm("Համար#", Language.RU))
        assertEquals("Number", Glossary.translateTerm("Համար#", Language.EN))
    }

    @Test
    fun ocrVariantHamarahIsTranslatedAsNumber() {
        assertEquals("Номер", Glossary.translateTerm("Համարհ", Language.RU))
        assertEquals("Number", Glossary.translateTerm("Համարհ", Language.EN))
        assertEquals("Номер: 201", Glossary.translateLine("Համարհ: 201", Language.RU))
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

    @Test
    fun menuLineTranslatesAsWholeEntity() {
        assertEquals("Berry mors", Glossary.translateLine("Հատապտղային մորս", Language.EN))
        assertEquals("Ягодный морс", Glossary.translateLine("Հատապտղային մորս", Language.RU))
        assertEquals("Beef kebab", Glossary.translateLine("Տավարի քյաբաբ", Language.EN))
    }

    @Test
    fun menuLineComposesKnownWordsAndKeepsNumbers() {
        assertEquals("Mojito 35 ml", Glossary.translateLine("Մոխիտո 35 մլ", Language.EN))
        assertEquals("Мохито 35 мл", Glossary.translateLine("Մոխիտո 35 мл", Language.RU))
        assertEquals("Steak NX vegetable", Glossary.translateLine("Սթեյք NX բուսական", Language.EN))
        assertEquals("Service 10%", Glossary.translateLine("Սպասարկում 10%", Language.EN))
    }

    @Test
    fun matchesLigatureAndTwoLetterConjunction() {
        assertEquals(
            "Jalapeno and cheese croquettes",
            Glossary.translateLine("Հալապենյոյով եւ պանրով կրոկետներ", Language.EN),
        )
        assertEquals(
            "Крокеты с халапеньо и сыром",
            Glossary.translateLine("Հալապենյոյով և պանրով կրոկետներ", Language.RU),
        )
    }

    @Test
    fun exactMenuPhraseWinsOverComposition() {
        assertEquals(
            "Beefsteak with 4 cheeses",
            Glossary.translateLine("Բիֆսթեյք 4 պանիր", Language.EN),
        )
        assertEquals(
            "Бифштекс 4 сыра",
            Glossary.translateLine("Բիֆսթեյք 4 պանիր", Language.RU),
        )
    }

    @Test
    fun armenianCaseIsIgnoredWhenMatchingTerms() {
        assertEquals("Время", Glossary.translateLine("ժամ", Language.RU))
        assertEquals("Time", Glossary.translateLine("ԺԱՄ", Language.EN))
    }

    @Test
    fun receiptTitleWithTimeIsTranslatedAsOneLine() {
        assertEquals(
            "Квитанция о покупке и продаже валюты Время:18:38:09",
            Glossary.translateLine(
                "ԱՐՏԱՐԺՈՒՅԹԻ ԱՌՔ ՈՒ ՎԱՃԱՌՔԻ ՎԵՐԱԲԵՐՅԱԼ ԱՆԴՈՐՐԱԳԻՐ ժամ:18:38:09",
                Language.RU,
            ),
        )
    }

    @Test
    fun lineWithUnknownArmenianWordIsNotTranslated() {
        assertNull(Glossary.translateLine("Սթեյք զարմանալի", Language.EN))
    }

    @Test
    fun lineWithoutArmenianIsNotTranslated() {
        assertNull(Glossary.translateLine("12345 Heets Amber", Language.EN))
        assertNull(Glossary.translateLine("", Language.EN))
    }

    @Test
    fun tableLabelsAreTranslatedFromMenuGlossary() {
        assertEquals("Name", Glossary.translateLine("Անվանումը", Language.EN))
        assertEquals("Total", Glossary.translateLine("Վերջնահաշիվ", Language.EN))
    }
}
