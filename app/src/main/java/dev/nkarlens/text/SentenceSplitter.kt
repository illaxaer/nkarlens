package dev.nkarlens.text

/**
 * Splits an OCR block text into sentence-sized chunks for NMT.
 *
 * Rules (conservative: prefer keeping fragments together over cutting inside a sentence):
 *  - Cut after `. ! ? … ;` and the Armenian full stop (normalised to `:` by
 *    [TextNormalizer]). `:` is a terminator only when followed by whitespace/end
 *    and not immediately preceded by a digit (so `18:30` is not split).
 *  - The terminator stays in its chunk; trailing closing quotes/brackets are absorbed.
 *  - A `.` followed by a lowercase letter is treated as an abbreviation/initial and
 *    does NOT cut.
 *  - A line with no terminator followed by a line whose first non-space char is an
 *    uppercase Armenian letter or a bullet cuts between the lines; otherwise the
 *    lines are joined with a space (skleyka). A line whose first non-space char is
 *    a digit or `(` cuts ONLY when the current chunk is an all-caps label (see
 *    [ArmenianCase]) or ends with a terminator; otherwise glue. This keeps receipt
 *    rows under ALL-CAPS headers separate without tearing prose or line-split clocks.
 *  - Bullets (`• - — – * ▪ ◦ ‣`, only at line start) start a new chunk.
 *
 * Empty/whitespace-only chunks are dropped.
 */
object SentenceSplitter {
    /** A chunk produced by [splitDetailed], with a flag indicating whether it started on a new line. */
    data class Chunk(val text: String, val lineBreak: Boolean)

    private val TERMINATORS = setOf('.', '!', '?', '…', ';', '։', '՜', '՞')
    private val BULLETS = setOf('•', '-', '—', '–', '*', '▪', '◦', '‣')
    private val CLOSING = setOf('»', '"', '\'', ')', ']', '}', '”', '’', '›', '»')

    fun splitDetailed(text: String): List<Chunk> {
        val src = text.trim()
        if (src.isEmpty()) return emptyList()

        val n = src.length
        val result = mutableListOf<String>()
        val breaks = mutableListOf<Boolean>()
        val cur = StringBuilder()
        var curBreak = false
        var i = 0

        fun pushCur() {
            val t = cur.toString().trim()
            if (t.isNotEmpty()) {
                result.add(t)
                breaks.add(curBreak)
            }
            cur.setLength(0)
            curBreak = false
        }

        fun isClosing(c: Char): Boolean = c in CLOSING
        fun isBullet(c: Char): Boolean = c in BULLETS
        fun isArmenianUpper(c: Char): Boolean = c in 'Ա'..'Ֆ'
        fun isLowercaseLetter(c: Char): Boolean =
            (c in 'ա'..'ֆ') || (c in 'a'..'z')

        while (i < n) {
            val ch = src[i]
            if (ch == '\n') {
                var j = i
                while (j < n && src[j] == '\n') j++
                var k = j
                while (k < n && src[k].isWhitespace() && src[k] != '\n') k++
                val nextChar = if (k < n && src[k] != '\n') src[k] else null

                val trimmedCur = cur.toString().trimEnd()
                var idx = trimmedCur.length - 1
                while (idx >= 0 && isClosing(trimmedCur[idx])) idx--
                val last = if (idx >= 0) trimmedCur[idx] else null
                val curEndsTerm = when (last) {
                    null -> false
                    ':' -> {
                        val prev = if (idx > 0) trimmedCur[idx - 1] else null
                        !(prev != null && prev.isDigit())
                    }
                    else -> last in TERMINATORS
                }

                if (cur.toString().trim().isEmpty()) {
                    curBreak = true
                    i = k
                    continue
                }
                val cut = curEndsTerm ||
                    (nextChar != null && (isBullet(nextChar) || isArmenianUpper(nextChar) ||
                        ((nextChar.isDigit() || nextChar == '(') && ArmenianCase.isAllCaps(cur.toString()))))
                if (cut) {
                    pushCur()
                    curBreak = true
                } else {
                    if (cur.isNotEmpty() && !cur.last().isWhitespace()) cur.append(' ')
                }
                i = k
                continue
            }

            cur.append(ch)

            val isTerm = when (ch) {
                in TERMINATORS -> true
                ':' -> {
                    var j = i + 1
                    while (j < n && isClosing(src[j])) j++
                    val next = if (j < n) src[j] else null
                    val prev = if (i > 0) src[i - 1] else null
                    (next == null || next.isWhitespace() || next == '\n') &&
                        !(prev != null && prev.isDigit())
                }
                else -> false
            }

            if (isTerm) {
                var j = i + 1
                while (j < n && isClosing(src[j])) {
                    cur.append(src[j])
                    j++
                }
                var k = j
                while (k < n && src[k].isWhitespace() && src[k] != '\n') k++
                val nextChar = if (k < n && src[k] != '\n') src[k] else null
                val abbrev = (ch == '.' || ch == '…') &&
                    nextChar != null && isLowercaseLetter(nextChar)

                if (!abbrev) {
                    val hadNewline = k < n && src[k] == '\n'
                    pushCur()
                    curBreak = hadNewline
                    i = k
                    if (i > n) i = n
                    continue
                }
            }

            i++
        }

        pushCur()
        return result.zip(breaks).map { Chunk(it.first, it.second) }
    }

    fun split(text: String): List<String> = splitDetailed(text).map { it.text }
}