package dev.nkarlens.text

/**
 * Conservative receipt/field parser.
 *
 * The parser only takes over a block when it can recognize the whole line as a known field.
 * Everything else is either protected (digits, dates, phones, currency) and passed to NMT, or
 * translated as free text. It never invents a value that was not present in the OCR output.
 */
class ReceiptParser {

    private data class LabelSpec(val type: ReceiptFieldType, val regex: Regex)

    private val labelSpecs = listOf(
        LabelSpec(ReceiptFieldType.TOTAL, labelRegex("Ընդհանուր\\s+գումար[ը]?|Ընդամենը|Գումար[ը]?|Total")),
        LabelSpec(ReceiptFieldType.DISCOUNT, labelRegex("Զեղչ[ը]?|Discount")),
        LabelSpec(ReceiptFieldType.VAT, labelRegex("ԱԱՀ|VAT")),
        LabelSpec(ReceiptFieldType.DATE, labelRegex("Ամսաթիվ|Дата|Date")),
        LabelSpec(ReceiptFieldType.TIME, labelRegex("Ժամ|Время|Time")),
        LabelSpec(
            ReceiptFieldType.PHONE,
            labelRegex("(?:Հեռ\\.?|Հեռախոս|Телефон|Phone)(?:\\s+համար)?"),
        ),
        LabelSpec(ReceiptFieldType.STORE, labelRegex("Խանութ(?:\\s+համար)?|Магазин|Store")),
        LabelSpec(ReceiptFieldType.PREPAYMENT, labelRegex("Կանխավճար|Предоплата|Prepayment")),
        LabelSpec(
            ReceiptFieldType.PAYMENT_METHOD,
            labelRegex("Վճարման\\s+եղանակ|Способ\\s+оплаты|Payment\\s+method"),
        ),
        LabelSpec(ReceiptFieldType.QUANTITY, labelRegex("Քանակ|Количество|Quantity")),
        LabelSpec(ReceiptFieldType.PRICE, labelRegex("Գին|Цена|Price")),
        LabelSpec(ReceiptFieldType.BILL, labelRegex("Հաշիվ|Счёт|Bill")),
        LabelSpec(ReceiptFieldType.AGENT, labelRegex("Գործակալ|Агент|Agent")),
    )

    fun looksLikeReceipt(text: String): Boolean {
        val normalized = TextNormalizer.normalize(text)
        val hasLabel = normalized.lines().any { line ->
            line.isNotBlank() && labelSpecs.any { it.regex.containsMatchIn(line) }
        }
        return hasLabel ||
            (CURRENCY_REGEX.containsMatchIn(normalized) && NUMBER_REGEX.containsMatchIn(normalized)) ||
            PHONE_LABEL_REGEX.containsMatchIn(normalized)
    }

    fun parse(text: String, receiptContext: Boolean = false): ReceiptParseResult {
        val normalized = TextNormalizer.normalize(text)
        val lines = normalized.lines().map { it.trim() }.filter { it.isNotEmpty() }

        val fields = mutableListOf<ReceiptField>()
        val unparsedLines = mutableListOf<String>()
        for (line in lines) {
            val field = parseLine(line)
            if (field != null) {
                fields += field
            } else {
                unparsedLines += line
            }
        }

        val receiptLike = fields.isNotEmpty() || looksLikeReceipt(normalized)
        val strategy = when {
            fields.isEmpty() ->
                if (receiptContext && hasAmountOrDate(normalized)) {
                    ParseStrategy.PROTECT_AND_NMT
                } else {
                    ParseStrategy.NMT_ONLY
                }

            fields.any { it.type == ReceiptFieldType.ITEM } -> ParseStrategy.PROTECT_AND_NMT
            unparsedLines.isNotEmpty() -> ParseStrategy.PROTECT_AND_NMT
            fields.any { it.type == ReceiptFieldType.AGENT && PHONE_REGEX.containsMatchIn(it.valueOriginal) } ->
                ParseStrategy.PROTECT_AND_NMT

            else -> ParseStrategy.PARSER_ONLY
        }

        return ReceiptParseResult(
            fields = fields,
            protectedSpans = findProtectedSpans(normalized),
            strategy = strategy,
            unparsedText = unparsedLines.joinToString("\n"),
            receiptLike = receiptLike,
        )
    }

    fun findProtectedSpans(text: String): List<TextSpan> {
        val spans = mutableListOf<TextSpan>()
        for (regex in PROTECTED_REGEXES) {
            for (match in regex.findAll(text)) {
                if (match.range.last >= match.range.first) {
                    spans += TextSpan(match.range.first, match.range.last + 1)
                }
            }
        }
        return mergeSpans(spans)
    }

    private fun parseLine(line: String): ReceiptField? {
        for (spec in labelSpecs) {
            val match = spec.regex.matchEntire(line) ?: continue
            val value = match.groups["value"]?.value?.trim().orEmpty()
            if (value.isEmpty()) continue
            val label = match.groups["label"]?.value?.trim()
            return buildField(spec.type, label, value, line)
        }
        return parseItemLine(line)
    }

    private fun buildField(
        type: ReceiptFieldType,
        label: String?,
        value: String,
        line: String,
    ): ReceiptField {
        var normalizedValue = value
        var currency: String? = null

        when (type) {
            ReceiptFieldType.TOTAL,
            ReceiptFieldType.DISCOUNT,
            ReceiptFieldType.VAT,
            ReceiptFieldType.PREPAYMENT,
            ReceiptFieldType.PRICE,
            -> {
                val parsed = parseAmount(value)
                normalizedValue = parsed.first
                currency = parsed.second
            }

            ReceiptFieldType.DATE -> normalizedValue = parseDate(value)
            ReceiptFieldType.PHONE -> normalizedValue = normalizePhone(value)
            ReceiptFieldType.BILL -> normalizedValue = stripBillPrefix(value)
            ReceiptFieldType.STORE -> normalizedValue = stripStorePrefix(value)
            ReceiptFieldType.QUANTITY -> normalizedValue = value.trim()
            else -> normalizedValue = value.trim()
        }

        return ReceiptField(
            type = type,
            labelOriginal = label,
            valueOriginal = value,
            valueNormalized = normalizedValue,
            currency = currency,
            confidence = if (type == ReceiptFieldType.ITEM) 70 else 90,
            span = TextSpan(0, line.length),
        )
    }

    private fun parseItemLine(line: String): ReceiptField? {
        val separatorMatch = ITEM_SEPARATOR_REGEX.matchEntire(line)
        val spaceMatch = if (separatorMatch == null) ITEM_SPACE_REGEX.matchEntire(line) else null
        val match = separatorMatch ?: spaceMatch ?: return null

        val name = match.groups["name"]?.value?.trim().orEmpty()
        val amount = match.groups["amount"]?.value?.trim().orEmpty()
        val currency = match.groups["currency"]?.value?.trim()?.ifBlank { null }
        if (name.isEmpty() || amount.isEmpty() || name.none { it.isLetter() }) return null

        return ReceiptField(
            type = ReceiptFieldType.ITEM,
            labelOriginal = name,
            valueOriginal = line,
            valueNormalized = amount,
            currency = currency,
            confidence = 70,
            span = TextSpan(0, line.length),
        )
    }

    private fun parseAmount(value: String): Pair<String, String?> {
        val currencyMatch = CURRENCY_REGEX.find(value)
        val currency = currencyMatch?.value
        val withoutCurrency = if (currencyMatch != null) {
            value.removeRange(currencyMatch.range).trim()
        } else {
            value.trim()
        }

        val match = AMOUNT_REGEX.matchEntire(withoutCurrency)
        if (match == null) return withoutCurrency to currency

        val amount = match.groupValues[1].trim()
        val percent = match.groupValues[2]
        val normalized = if (percent.isNotEmpty()) "$amount %" else amount
        return normalized to currency
    }

    private fun parseDate(value: String): String {
        val trimmed = value.trim()
        // Compact Armenian fiscal-receipt timestamps without separators: DDMMYYYYHHMMSS or DDMMYYYY.
        val compact = trimmed.replace(Regex("\\s+"), "")
        if (compact.matches(Regex("\\d{14}"))) {
            return "${compact.substring(0, 2)}/${compact.substring(2, 4)}/${compact.substring(4, 8)} " +
                "${compact.substring(8, 10)}:${compact.substring(10, 12)}:${compact.substring(12, 14)}"
        }
        if (compact.matches(Regex("\\d{8}"))) {
            return "${compact.substring(0, 2)}/${compact.substring(2, 4)}/${compact.substring(4, 8)}"
        }
        val match = DATE_VALUE_REGEX.find(trimmed) ?: return trimmed
        val date = match.groupValues[1]
        val time = match.groupValues[2]
        return if (time.isNotEmpty()) "$date $time" else date
    }

    private fun normalizePhone(value: String): String {
        val match = PHONE_REGEX.find(value) ?: return value.trim()
        return match.value.trim()
    }

    private fun stripBillPrefix(value: String): String =
        value.trim().removePrefix("N ").removePrefix("№ ").removePrefix("# ").trim()

    private fun stripStorePrefix(value: String): String =
        value.trim().removePrefix("համար ").removePrefix("Համար ").trim()

    private fun hasAmountOrDate(text: String): Boolean =
        DATE_VALUE_REGEX.containsMatchIn(text) ||
            TIME_REGEX.containsMatchIn(text) ||
            AMOUNT_WITH_CURRENCY_REGEX.containsMatchIn(text) ||
            BARE_LONG_NUMBER_REGEX.containsMatchIn(text)

    private fun mergeSpans(spans: List<TextSpan>): List<TextSpan> {
        if (spans.isEmpty()) return emptyList()
        val sorted = spans.sortedBy { it.start }
        val merged = mutableListOf<TextSpan>()
        for (span in sorted) {
            val last = merged.lastOrNull()
            if (last != null && span.start <= last.end) {
                merged[merged.lastIndex] = TextSpan(last.start, maxOf(last.end, span.end))
            } else {
                merged += span
            }
        }
        return merged
    }

    private fun labelRegex(labelPattern: String): Regex = Regex(
        "^\\s*(?<label>$labelPattern)(?=\\s|[,:：]|\\d|\$)\\s*[,:：]?\\s*(?<value>.+?)\\s*\$",
        RegexOption.IGNORE_CASE,
    )

    companion object {
        private const val CURRENCY_PATTERN = "(?:դրամ|֏|AMD|\\\$|€)"

        private val CURRENCY_REGEX = Regex(CURRENCY_PATTERN, RegexOption.IGNORE_CASE)
        private val PHONE_LABEL_REGEX = Regex("(?:Հեռ\\.?|Հեռախոս|Телефон|Phone)", RegexOption.IGNORE_CASE)
        private val DATE_VALUE_REGEX = Regex("(\\d{1,2}[./]\\d{1,2}[./]\\d{2,4})(?:\\s+(\\d{1,2}:\\d{2}(?::\\d{2})?))?")
        private val TIME_REGEX = Regex("\\d{1,2}:\\d{2}(?::\\d{2})?")
        private val PHONE_REGEX = Regex("\\+?\\d(?:[\\d\\s\\-()]*\\d){6,}")
        private val NUMBER_REGEX = Regex("\\d[\\d\\s.,]*\\d|\\d")
        private val BARE_LONG_NUMBER_REGEX = Regex("\\d{5,}")
        private val AMOUNT_REGEX = Regex("^([0-9][0-9\\s.,]*)\\s*(%?)\$")
        private val AMOUNT_WITH_CURRENCY_REGEX = Regex("\\d[\\d\\s.,]*\\s*$CURRENCY_PATTERN", RegexOption.IGNORE_CASE)

        private val ITEM_SEPARATOR_REGEX = Regex(
            "^\\s*(?<name>.+?)\\s*(?:—|–|-|:)\\s*(?<amount>\\d[\\d\\s.,]*)\\s*(?<currency>$CURRENCY_PATTERN)?\\s*\$",
            RegexOption.IGNORE_CASE,
        )
        private val ITEM_SPACE_REGEX = Regex(
            "^\\s*(?<name>.+?)\\s+(?<amount>\\d[\\d\\s.,]*)\\s*(?<currency>$CURRENCY_PATTERN)\\s*\$",
            RegexOption.IGNORE_CASE,
        )

        private val PROTECTED_REGEXES = listOf(
            DATE_VALUE_REGEX,
            TIME_REGEX,
            PHONE_REGEX,
            Regex("\\d+(?:[.,]\\d+)?\\s*%"),
            NUMBER_REGEX,
            CURRENCY_REGEX,
        )
    }
}
