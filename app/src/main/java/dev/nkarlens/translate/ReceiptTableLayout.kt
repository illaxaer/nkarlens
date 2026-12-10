package dev.nkarlens.translate

import dev.nkarlens.domain.ArmenianTextFilter
import dev.nkarlens.ocr.BoundingBox
import dev.nkarlens.ocr.OcrLine

/**
 * One rendered cell of a receipt table.
 *
 * Text cells ([translatable] = true) contain Armenian and go through glossary/NMT.
 * Everything else (numbers, Latin brands, separators) is copied verbatim so the
 * table keeps its amounts and codes.
 */
internal data class TableCell(
    val text: String,
    val left: Int,
    val translatable: Boolean,
)

/**
 * Conservative detector for receipt-like tables built from OCR lines.
 *
 * A block is treated as a table only when it has at least two visual rows that
 * contain both an Armenian text line and a numeric line without Armenian. Prose
 * paragraphs have no such rows, so they keep the usual sentence-level translation
 * and long paragraphs are never split cell by cell.
 */
internal object ReceiptTableLayout {

    // DSC_0036: вторая строка переноса «ձևով» перекрывает первую на 34%
    // (24 px из 71). Порог 0.45 разрывал одну позицию меню на две ячейки.
    // Соседние строки таблицы не перекрываются вовсе, поэтому 0.30 безопасен.
    private const val MIN_VERTICAL_OVERLAP_RATIO = 0.30
    private const val MIN_ITEM_OVERLAP_RATIO = 0.4
    private const val MAX_LINES_PER_ROW = 8
    private const val MIN_LINES = 4

    fun detect(lines: List<OcrLine>): List<List<OcrLine>>? {
        if (lines.size < MIN_LINES) return null

        val parent = IntArray(lines.size) { it }
        fun find(value: Int): Int {
            var current = value
            while (parent[current] != current) {
                parent[current] = parent[parent[current]]
                current = parent[current]
            }
            return current
        }

        fun union(first: Int, second: Int) {
            val a = find(first)
            val b = find(second)
            if (a != b) parent[b] = a
        }

        for (i in lines.indices) {
            for (j in i + 1 until lines.size) {
                if (verticalOverlapRatio(lines[i].bbox, lines[j].bbox) >= MIN_VERTICAL_OVERLAP_RATIO) {
                    union(i, j)
                }
            }
        }

        val rows = lines.indices
            .groupBy { find(it) }
            .values
            .map { indices ->
                indices
                    .map { lines[it] }
                    .sortedWith(compareBy({ it.bbox.top }, { it.bbox.left }))
            }
            .sortedBy { row -> row.minOf { it.bbox.top } }

        if (rows.any { it.size > MAX_LINES_PER_ROW }) return null

        val rowsWithBoth = rows.count { row ->
            row.any { ArmenianTextFilter.isArmenianDominant(it.text) } &&
                row.any { line ->
                    !ArmenianTextFilter.isArmenianDominant(line.text) && line.text.any(Char::isDigit)
                }
        }

        return rows.takeIf { rowsWithBoth >= 2 && rowsWithBoth * 2 >= rows.size }
    }

    fun cells(row: List<OcrLine>): List<TableCell> {
        val immutable = row
            .filter { !ArmenianTextFilter.isArmenianDominant(it.text) }
            .map { TableCell(it.text.trim(), it.bbox.left, translatable = false) }

        val prepared = row
            .filter { ArmenianTextFilter.isArmenianDominant(it.text) }
            .sortedWith(compareBy({ it.bbox.top }, { it.bbox.left }))
            .map { line ->
                val (text, suffix) = splitNumericSuffix(line.text)
                PreparedLine(line, text, suffix)
            }

        val groups = mutableListOf<MutableList<PreparedLine>>()
        for (item in prepared) {
            val group = groups.lastOrNull()
            if (group != null &&
                horizontalOverlapRatio(group.last().line.bbox, item.line.bbox) >=
                MIN_ITEM_OVERLAP_RATIO
            ) {
                group += item
            } else {
                groups += mutableListOf(item)
            }
        }

        val textCells = groups.mapNotNull { group ->
            val text = group.map { it.text }.filter { it.isNotEmpty() }.joinToString(" ")
            if (text.isEmpty()) {
                null
            } else {
                TableCell(text, group.minOf { it.line.bbox.left }, translatable = true)
            }
        }

        val suffixCells = prepared.mapNotNull { item ->
            if (item.suffix.isEmpty()) {
                null
            } else {
                TableCell(item.suffix, item.line.bbox.right, translatable = false)
            }
        }

        return (textCells + immutable + suffixCells).sortedBy { it.left }
    }

    private data class PreparedLine(
        val line: OcrLine,
        val text: String,
        val suffix: String,
    )

    /**
     * A table row merged by [dev.nkarlens.ocr.paddle.BoxMerger] arrives as one
     * OCR line: `Սպասարկում 10% 1,00 3235 3235`. The trailing numeric columns
     * must be copied, not translated, so split them off before NMT. Tokens such
     * as `250/40g` or `350702Օգր` also contain digits and belong to the
     * immutable side, while a number inside an item name (`Բիֆսթեյք 4 պանիր`)
     * is followed by a word and stays in the translatable cell.
     */
    private fun splitNumericSuffix(text: String): Pair<String, String> {
        val tokens = text.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        var index = tokens.size
        while (index > 0 && tokens[index - 1].any(Char::isDigit)) index--
        if (index == tokens.size) return text.trim() to ""
        return tokens.subList(0, index).joinToString(" ") to
            tokens.subList(index, tokens.size).joinToString(" ")
    }

    private fun verticalOverlapRatio(first: BoundingBox, second: BoundingBox): Double {
        val overlap = minOf(first.bottom, second.bottom) - maxOf(first.top, second.top)
        if (overlap <= 0) return 0.0
        val minHeight = minOf(first.height, second.height)
        if (minHeight <= 0) return 0.0
        return overlap.toDouble() / minHeight
    }

    private fun horizontalOverlapRatio(first: BoundingBox, second: BoundingBox): Double {
        val overlap = minOf(first.right, second.right) - maxOf(first.left, second.left)
        if (overlap <= 0) return 0.0
        val minWidth = minOf(first.width, second.width)
        if (minWidth <= 0) return 0.0
        return overlap.toDouble() / minWidth
    }
}
