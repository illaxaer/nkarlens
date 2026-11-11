package dev.nkarlens.text

import dev.nkarlens.domain.Language

/**
 * Renders a fully parsed receipt-like block without NMT.
 *
 * Values are kept as they were recognized (digit grouping, separators, order); only labels,
 * currency words and a few known product/unit terms are localized.
 */
object ReceiptRenderer {

    fun render(result: ReceiptParseResult, language: Language): String =
        result.fields.joinToString("\n") { renderField(it, language) }

    fun renderField(field: ReceiptField, language: Language): String {
        val label = Glossary.label(field.type, language)
        return when (field.type) {
            ReceiptFieldType.ITEM -> {
                val name = Glossary.translatePhrase(field.labelOriginal.orEmpty(), language)
                val value = formatValue(field, language)
                if (name.isBlank()) "$label: $value" else "$label: $name — $value"
            }

            else -> "$label: ${formatValue(field, language)}"
        }
    }

    private fun formatValue(field: ReceiptField, language: Language): String {
        var value = field.valueNormalized
        if (field.type == ReceiptFieldType.PAYMENT_METHOD ||
            field.type == ReceiptFieldType.ITEM ||
            field.type == ReceiptFieldType.QUANTITY
        ) {
            value = Glossary.translatePhrase(value, language)
        }
        val currency = field.currency
        if (currency != null) {
            value = "$value ${Glossary.localizeCurrency(currency, language)}"
        }
        return value.trim()
    }
}
