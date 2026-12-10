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

        val textLines = row
            .filter { ArmenianTextFilter.isArmenianDominant(it.text) }
            .sortedWith(compareBy({ it.bbox.top }, { it.bbox.left }))

        val groups = mutableListOf<MutableList<OcrLine>>()
        for (line in textLines) {
            val group = groups.lastOrNull()
            if (group != null &&
                horizontalOverlapRatio(group.last().bbox, line.bbox) >= MIN_ITEM_OVERLAP_RATIO
            ) {
                group += line
            } else {
                groups += mutableListOf(line)
            }
        }

        val textCells = groups.map { group ->
            TableCell(
                text = group.joinToString(" ") { it.text.trim() },
                left = group.minOf { it.bbox.left },
                translatable = true,
            )
        }

        return (textCells + immutable).sortedBy { it.left }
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
