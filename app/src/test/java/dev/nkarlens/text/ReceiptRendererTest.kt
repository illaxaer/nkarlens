package dev.nkarlens.text

import dev.nkarlens.domain.Language
import org.junit.Assert.assertEquals
import org.junit.Test

class ReceiptRendererTest {

    @Test
    fun rendersTotalInRussian() {
        val field = ReceiptField(
            type = ReceiptFieldType.TOTAL,
            labelOriginal = "Ընդհանուր գումարը",
            valueOriginal = "12 500 դրամ",
            valueNormalized = "12 500",
            currency = "դրամ",
        )
        assertEquals("Общая сумма: 12 500 драм", ReceiptRenderer.renderField(field, Language.RU))
    }

    @Test
    fun rendersTotalInEnglish() {
        val field = ReceiptField(
            type = ReceiptFieldType.TOTAL,
            labelOriginal = "Ընդհանուր գումարը",
            valueOriginal = "12 500 դրամ",
            valueNormalized = "12 500",
            currency = "դրամ",
        )
        assertEquals("Total: 12 500 drams", ReceiptRenderer.renderField(field, Language.EN))
    }

    @Test
    fun rendersItemWithTranslatedNameAndUnit() {
        val field = ReceiptField(
            type = ReceiptFieldType.ITEM,
            labelOriginal = "Կաթ 3.2%, 1 լ",
            valueOriginal = "Կաթ 3.2%, 1 լ — 850 դրամ",
            valueNormalized = "850",
            currency = "դրամ",
        )
        assertEquals(
            "Товар: Молоко 3.2%, 1 л — 850 драм",
            ReceiptRenderer.renderField(field, Language.RU),
        )
    }

    @Test
    fun rendersPaymentMethod() {
        val field = ReceiptField(
            type = ReceiptFieldType.PAYMENT_METHOD,
            labelOriginal = "Վճարման եղանակ",
            valueOriginal = "Կրեդիտ քարտ",
            valueNormalized = "Կրեդիտ քարտ",
        )
        assertEquals(
            "Способ оплаты: Кредитная карта",
            ReceiptRenderer.renderField(field, Language.RU),
        )
    }

    @Test
    fun dateAndPhoneStayUnchanged() {
        val date = ReceiptField(
            type = ReceiptFieldType.DATE,
            labelOriginal = "Ամսաթիվ",
            valueOriginal = "19/10/2026 16:56:41",
            valueNormalized = "19/10/2026 16:56:41",
        )
        val phone = ReceiptField(
            type = ReceiptFieldType.PHONE,
            labelOriginal = "Հեռ.",
            valueOriginal = "00000000",
            valueNormalized = "00000000",
        )
        assertEquals("Дата: 19/10/2026 16:56:41", ReceiptRenderer.renderField(date, Language.RU))
        assertEquals("Телефон: 00000000", ReceiptRenderer.renderField(phone, Language.RU))
    }

    @Test
    fun rendersQuantityWithUnit() {
        val field = ReceiptField(
            type = ReceiptFieldType.QUANTITY,
            labelOriginal = "Քանակ",
            valueOriginal = "2 հատ",
            valueNormalized = "2 հատ",
        )
        assertEquals("Количество: 2 шт.", ReceiptRenderer.renderField(field, Language.RU))
    }

    @Test
    fun rendersMultipleFieldsOnSeparateLines() {
        val result = ReceiptParseResult(
            fields = listOf(
                ReceiptField(
                    type = ReceiptFieldType.TOTAL,
                    labelOriginal = "Ընդհանուր գումարը",
                    valueOriginal = "3500 դրամ",
                    valueNormalized = "3500",
                    currency = "դրամ",
                ),
                ReceiptField(
                    type = ReceiptFieldType.DATE,
                    labelOriginal = "Ամսաթիվ",
                    valueOriginal = "19/10/2026",
                    valueNormalized = "19/10/2026",
                ),
            ),
            protectedSpans = emptyList(),
            strategy = ParseStrategy.PARSER_ONLY,
            unparsedText = "",
            receiptLike = true,
        )
        assertEquals(
            "Общая сумма: 3500 драм\nДата: 19/10/2026",
            ReceiptRenderer.render(result, Language.RU),
        )
    }
}
