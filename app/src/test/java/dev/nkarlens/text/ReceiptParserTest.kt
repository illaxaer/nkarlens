package dev.nkarlens.text

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReceiptParserTest {

    private val parser = ReceiptParser()

    @Test
    fun totalIsParserOnly() {
        val result = parser.parse("Ընդհանուր գումարը՝ 12 500 դրամ")
        assertEquals(ParseStrategy.PARSER_ONLY, result.strategy)
        assertEquals(1, result.fields.size)
        val field = result.fields.single()
        assertEquals(ReceiptFieldType.TOTAL, field.type)
        assertEquals("12 500", field.valueNormalized)
        assertEquals("դրամ", field.currency)
    }

    @Test
    fun dateAndTimeAreParserOnly() {
        val result = parser.parse("Ամսաթիվ 19/10/2026 16:56:41")
        assertEquals(ParseStrategy.PARSER_ONLY, result.strategy)
        val field = result.fields.single()
        assertEquals(ReceiptFieldType.DATE, field.type)
        assertEquals("19/10/2026 16:56:41", field.valueNormalized)
    }

    @Test
    fun compactDateWithoutSeparatorsIsParserOnly() {
        val result = parser.parse("Ամսաթիվ 01112026220957")
        assertEquals(ParseStrategy.PARSER_ONLY, result.strategy)
        val field = result.fields.single()
        assertEquals(ReceiptFieldType.DATE, field.type)
        assertEquals("01/11/2026 22:09:57", field.valueNormalized)
    }

    @Test
    fun compactDateWithoutTimeIsParserOnly() {
        val result = parser.parse("Ամսաթիվ 01112026")
        assertEquals(ParseStrategy.PARSER_ONLY, result.strategy)
        val field = result.fields.single()
        assertEquals(ReceiptFieldType.DATE, field.type)
        assertEquals("01/11/2026", field.valueNormalized)
    }

    @Test
    fun phoneIsParserOnly() {
        val result = parser.parse("Հեռ. համար 00000000")
        assertEquals(ParseStrategy.PARSER_ONLY, result.strategy)
        val field = result.fields.single()
        assertEquals(ReceiptFieldType.PHONE, field.type)
        assertEquals("00000000", field.valueNormalized)
    }

    @Test
    fun storeIsParserOnly() {
        val result = parser.parse("Խանութ համար 00000000")
        assertEquals(ParseStrategy.PARSER_ONLY, result.strategy)
        val field = result.fields.single()
        assertEquals(ReceiptFieldType.STORE, field.type)
        assertEquals("00000000", field.valueNormalized)
    }

    @Test
    fun agentWithoutPhoneIsParserOnly() {
        val result = parser.parse("Գործակալ Անի Պետրոսյան")
        assertEquals(ParseStrategy.PARSER_ONLY, result.strategy)
        assertEquals(ReceiptFieldType.AGENT, result.fields.single().type)
    }

    @Test
    fun agentWithPhoneIsProtectAndNmt() {
        val result = parser.parse("Գործակալ Անի Պետրոսյան, հեռ. 00000000")
        assertEquals(ParseStrategy.PROTECT_AND_NMT, result.strategy)
        assertEquals(ReceiptFieldType.AGENT, result.fields.single().type)
        assertTrue(result.protectedSpans.isNotEmpty())
    }

    @Test
    fun milkLineIsProtectAndNmt() {
        val result = parser.parse("Կաթ 3.2%, 1 լ — 850 դրամ")
        assertEquals(ParseStrategy.PROTECT_AND_NMT, result.strategy)
        val field = result.fields.single()
        assertEquals(ReceiptFieldType.ITEM, field.type)
        assertEquals("Կաթ 3.2%, 1 լ", field.labelOriginal)
        assertEquals("850", field.valueNormalized)
        assertEquals("դրամ", field.currency)
    }

    @Test
    fun freeTextWithTimeIsNmtOnly() {
        val result = parser.parse("Ժամը 14:35-ին կհանդիպենք")
        assertEquals(ParseStrategy.NMT_ONLY, result.strategy)
        assertTrue(result.fields.isEmpty())
        assertFalse(result.receiptLike)
    }

    @Test
    fun freeTextWithYearIsNmtOnly() {
        val result = parser.parse("2026 թվականին")
        assertEquals(ParseStrategy.NMT_ONLY, result.strategy)
    }

    @Test
    fun fullReceiptBlockIsProtectAndNmt() {
        val result = parser.parse(
            """
            Ընդհանուր գումարը՝ 12 500 դրամ
            Ամսաթիվ 19/10/2026 16:56:41
            Անդորրագիր N 000000000
            """.trimIndent(),
        )
        assertEquals(ParseStrategy.PROTECT_AND_NMT, result.strategy)
        assertEquals(2, result.fields.size)
        assertEquals("Անդորրագիր N 000000000", result.unparsedText)
    }

    @Test
    fun partialReceiptContextProtectsAmount() {
        val result = parser.parse("12 500 դրամ", receiptContext = true)
        assertEquals(ParseStrategy.PROTECT_AND_NMT, result.strategy)
        assertTrue(result.fields.isEmpty())
    }

    @Test
    fun vatPercentIsParserOnly() {
        val result = parser.parse("ԱԱՀ 20%")
        assertEquals(ParseStrategy.PARSER_ONLY, result.strategy)
        val field = result.fields.single()
        assertEquals(ReceiptFieldType.VAT, field.type)
        assertEquals("20 %", field.valueNormalized)
    }

    @Test
    fun discountIsParserOnly() {
        val result = parser.parse("Զեղչ 10%")
        assertEquals(ParseStrategy.PARSER_ONLY, result.strategy)
        assertEquals(ReceiptFieldType.DISCOUNT, result.fields.single().type)
    }

    @Test
    fun paymentMethodIsParserOnly() {
        val result = parser.parse("Վճարման եղանակ Կրեդիտ քարտ")
        assertEquals(ParseStrategy.PARSER_ONLY, result.strategy)
        assertEquals(ReceiptFieldType.PAYMENT_METHOD, result.fields.single().type)
    }

    @Test
    fun billIsParserOnly() {
        val result = parser.parse("Հաշիվ N 000000000")
        assertEquals(ParseStrategy.PARSER_ONLY, result.strategy)
        val field = result.fields.single()
        assertEquals(ReceiptFieldType.BILL, field.type)
        assertEquals("000000000", field.valueNormalized)
    }

    @Test
    fun prepaymentIsParserOnly() {
        val result = parser.parse("Կանխավճար 3500")
        assertEquals(ParseStrategy.PARSER_ONLY, result.strategy)
        assertEquals("3500", result.fields.single().valueNormalized)
    }

    @Test
    fun quantityKeepsUnit() {
        val result = parser.parse("Քանակ 2 հատ")
        assertEquals(ParseStrategy.PARSER_ONLY, result.strategy)
        assertEquals("2 հատ", result.fields.single().valueNormalized)
    }

    @Test
    fun priceKeepsCurrency() {
        val result = parser.parse("Գին 850 դրամ")
        assertEquals(ParseStrategy.PARSER_ONLY, result.strategy)
        val field = result.fields.single()
        assertEquals(ReceiptFieldType.PRICE, field.type)
        assertEquals("850", field.valueNormalized)
        assertEquals("դրամ", field.currency)
    }

    @Test
    fun protectedSpansMergeDateAndTime() {
        val spans = parser.findProtectedSpans("Ամսաթիվ 19/10/2026 16:56:41")
        assertTrue(spans.any { span ->
            "19/10/2026 16:56:41" ==
                "Ամսաթիվ 19/10/2026 16:56:41".substring(span.start, span.end)
        })
    }

    @Test
    fun multiLineTableBlockLooksLikeReceipt() {
        val block = """
            Քանակ Գին Գումար
            1,00 3235 3235
            Սպասարկում 10% 1,00 3 235 3 235
        """.trimIndent()
        assertTrue(parser.looksLikeReceipt(block))
    }

    @Test
    fun plainProseBlockIsNotReceipt() {
        val block = "Երեկ գնացինք շուկա և գնեցինք միրգ ու բանջարեղեն։\nԵղանակը շատ լավ էր։"
        assertFalse(parser.looksLikeReceipt(block))
    }
}
