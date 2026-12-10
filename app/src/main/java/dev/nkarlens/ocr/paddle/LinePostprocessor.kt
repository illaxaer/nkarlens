package dev.nkarlens.ocr.paddle

import dev.nkarlens.ocr.BoundingBox
import dev.nkarlens.ocr.OcrLine

/**
 * Line-level OCR cleanup applied before block segmentation.
 *
 * The rules are constrained to the text and geometry of recognized lines: no
 * det/rec code, models, or segmentation are involved. Thresholds come from the
 * 25-photo measurement in the postprocessing spec (§5).
 */
object LinePostprocessor {

    /** Measured maximum edge band needed by garbage lines, plus 25% headroom. */
    private const val EDGE_MARGIN_PCT = 18.0

    /** Measured maximum center-distance/height of isolated garbage, plus 25% headroom. */
    private const val ISOLATION_RADIUS_FACTOR = 4.0

    /** Measured maximum quantity-fragment width/height ratio plus 25% headroom. */
    private const val R2_NARROW_WIDTH_FACTOR = 2.5

    private const val R2_MAX_VISIBLE_CHARS = 3

    private val quantityPattern = Regex("\\d{1,2}\\s?\\p{L}")
    private val tokenSeparator = Regex("\\s+")
    private val armenianRun4 = Regex("[\\u0530-\\u058F]{4,}")

    // `Հ` is repaired only when preceded by a digit plus whitespace: without
    // that guard `Հ43Հ 00471352` (taxpayer ID) would become `Հ432 00471352`.
    // Whitespace after `Հ` is optional — `250 Հ400` is still repaired.
    private val r4AmountBeforeSeparator = Regex("(\\d\\s{1,2})Հ(\\s{0,2}[,.])")
    private val r4AmountBeforeDigit = Regex("(\\d\\s{1,2})Հ(\\s{0,2}\\d)")
    // A total can arrive on its own line as `Հ,400`: without a preceding digit
    // the amount rules above cannot see it, and it is still numeric context.
    private val r4AmountLineStart = Regex("^(\\s*)Հ(?=\\s*[,.]\\s*\\d{1,3}\\b)")
    private val r4LeadingOh = Regex("[ՕОO](?=\\d{4,})")
    private val r4TimeZero = Regex("(\\d{1,2}:)([оoO])(?=\\d)")
    private val r3JoinAmount = Regex("([,.])\\s+(\\d{1,3}\\b)")

    fun postprocess(lines: List<OcrLine>, imageWidth: Int, imageHeight: Int): List<OcrLine> {
        if (lines.isEmpty()) return lines
        return lines
            .filterIndexed { index, line ->
                !isGarbageLine(line, lines, index, imageWidth, imageHeight) &&
                    !isQuantityFragment(line)
            }
            .map(::normalizeText)
    }

    /** R4 (numeric homoglyphs) then R3 (spaces inside numbers), rebuilding words. */
    private fun normalizeText(line: OcrLine): OcrLine {
        var text = line.text
        text = r4AmountBeforeSeparator.replace(text) { m ->
            m.groupValues[1] + "2" + m.groupValues[2]
        }
        text = r4AmountBeforeDigit.replace(text) { m ->
            m.groupValues[1] + "2" + m.groupValues[2]
        }
        text = r4AmountLineStart.replace(text) { m ->
            m.groupValues[1] + "2"
        }
        text = r4LeadingOh.replace(text, "0")
        text = r4TimeZero.replace(text) { m ->
            m.groupValues[1] + "0"
        }
        text = r3JoinAmount.replace(text) { m ->
            m.groupValues[1] + m.groupValues[2]
        }
        text = normalizeNumericTokens(text)
        if (text == line.text) return line
        return OcrLine(
            text = text,
            confidence = line.confidence,
            bbox = line.bbox,
            words = PaddleOcrEngine.synthesizeWords(text, line.bbox, line.confidence),
        )
    }

    /**
     * Numeric-only tokens are the most common OCR homoglyph victims: `2о00`
     * (Cyrillic о), `2o0` (Latin o) and stray closing brackets. Only tokens
     * that already contain a digit and whose letters are exclusively o/O are
     * repaired, so product names like `350702Огр` stay untouched.
     */
    private val OH_LETTERS = setOf('o', 'O', 'о', 'О')

    private fun normalizeNumericTokens(text: String): String =
        Regex("\\S+").replace(text) { match ->
            val token = match.value
            if (token.none(Char::isDigit)) return@replace token
            var normalized = token
            val letters = token.filter(Char::isLetter)
            if (letters.isNotEmpty() && letters.all { it in OH_LETTERS }) {
                normalized = buildString(normalized.length) {
                    for (ch in normalized) append(if (ch in OH_LETTERS) '0' else ch)
                }
            }
            val open = normalized.count { it == '(' }
            val close = normalized.count { it == ')' }
            if (open != close) {
                normalized = normalized.replace("(", "").replace(")", "")
            }
            normalized
        }

    /** R1: text looks like OCR garbage and sits at the edge or in isolation. */
    private fun isGarbageLine(
        line: OcrLine,
        lines: List<OcrLine>,
        index: Int,
        imageWidth: Int,
        imageHeight: Int,
    ): Boolean {
        if (!garbageTextLike(line.text)) return false
        val tokens = tokensOf(line.text)
        // Serial numbers and receipt keys are content even when they look mixed.
        if (tokens.any { token -> token.count { it.isDigit() } >= 5 }) return false
        if (tokens.any { token -> token.count { it.isLetter() } >= 3 && token.none { it.isDigit() } }) return false
        if (armenianRun4.containsMatchIn(line.text)) return false
        if (isSingleTokenGarbage(tokens)) return true
        return nearEdge(line.bbox, imageWidth, imageHeight) || isIsolated(line, lines, index)
    }

    /**
     * A lone long mixed token is garbage regardless of geometry: no real word
     * mixes script letters with this many digits, and a serial of 5+ digits was
     * already exempted above.
     */
    private fun isSingleTokenGarbage(tokens: List<String>): Boolean {
        if (tokens.size != 1) return false
        val token = tokens[0]
        return token.length >= 8 &&
            token.count { it.isLetter() } >= 4 &&
            token.count { it.isDigit() } >= 3
    }

    private fun garbageTextLike(text: String): Boolean {
        val scripts = text.mapNotNull(::scriptOf).toSet()
        if (scripts.size >= 3) return true
        // A token with real words plus digits is garbage-like; one stray latin
        // letter in a price (`S50`, `S00`) must stay below this threshold.
        return tokensOf(text).any { token ->
            token.count { it.isLetter() } >= 4 && token.any { it.isDigit() }
        }
    }

    private fun scriptOf(ch: Char): Char? = when (ch.code) {
        in 0x0530..0x058F -> 'A' // Armenian
        in 0x0370..0x03FF -> 'G' // Greek
        in 0x0400..0x04FF -> 'C' // Cyrillic
        else -> if (ch in 'A'..'Z' || ch in 'a'..'z') 'L' else null // Latin
    }

    private fun tokensOf(text: String): List<String> =
        text.split(tokenSeparator).filter { it.isNotEmpty() }

    private fun nearEdge(bbox: BoundingBox, imageWidth: Int, imageHeight: Int): Boolean {
        val width = imageWidth.coerceAtLeast(1)
        val height = imageHeight.coerceAtLeast(1)
        val horizontal = minOf(bbox.left, width - bbox.right).toDouble() / width * 100
        val vertical = minOf(bbox.top, height - bbox.bottom).toDouble() / height * 100
        return horizontal <= EDGE_MARGIN_PCT || vertical <= EDGE_MARGIN_PCT
    }

    private fun isIsolated(line: OcrLine, lines: List<OcrLine>, index: Int): Boolean {
        val ownHeight = line.bbox.height.coerceAtLeast(1)
        val nearest = lines.indices
            .filter { it != index }
            .minOfOrNull { other -> line.bbox.centerDistance(lines[other].bbox).toDouble() / ownHeight }
            ?: Double.POSITIVE_INFINITY
        return nearest > ISOLATION_RADIUS_FACTOR
    }

    /** R2: quantity fragments such as `1 է` / `1N` in a narrow box. */
    private fun isQuantityFragment(line: OcrLine): Boolean {
        val text = line.text.trim()
        if (text.count { !it.isWhitespace() } > R2_MAX_VISIBLE_CHARS) return false
        if (quantityPattern.matchEntire(text) == null) return false
        val bbox = line.bbox
        if (bbox.height <= 0) return false
        return bbox.width <= R2_NARROW_WIDTH_FACTOR * bbox.height
    }
}
