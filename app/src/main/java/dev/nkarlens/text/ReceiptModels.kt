package dev.nkarlens.text

enum class ReceiptFieldType {
    TOTAL,
    DISCOUNT,
    VAT,
    DATE,
    TIME,
    PHONE,
    STORE,
    PREPAYMENT,
    PAYMENT_METHOD,
    QUANTITY,
    PRICE,
    ITEM,
    BILL,
    AGENT,
    CURRENCY,
    UNKNOWN,
}

/** Half-open character range in a normalized string: [start, end). */
data class TextSpan(val start: Int, val end: Int) {
    init {
        require(start >= 0) { "start must be non-negative" }
        require(end >= start) { "end must be >= start" }
    }

    val length: Int get() = end - start
}

data class ReceiptField(
    val type: ReceiptFieldType,
    val labelOriginal: String?,
    val valueOriginal: String,
    val valueNormalized: String,
    val currency: String? = null,
    val confidence: Int = 80,
    val span: TextSpan? = null,
)

enum class ParseStrategy {
    PARSER_ONLY,
    PROTECT_AND_NMT,
    NMT_ONLY,
}

data class ReceiptParseResult(
    val fields: List<ReceiptField>,
    val protectedSpans: List<TextSpan>,
    val strategy: ParseStrategy,
    val unparsedText: String,
    val receiptLike: Boolean,
)
