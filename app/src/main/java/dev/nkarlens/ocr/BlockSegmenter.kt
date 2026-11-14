package dev.nkarlens.ocr

/**
 * Groups OCR lines into visual blocks using geometry only.
 *
 * Tesseract's own block/paragraph ids are not reliable for receipts: on the reference photo it
 * put lines 1-5 into one block and lines 6-9 into another. The rules below are deliberately
 * simple and explainable; they work well for single-column documents and keep columns apart.
 */
object BlockSegmenter {

    private const val MAX_VERTICAL_GAP_FACTOR = 0.55f
    private const val MAX_VERTICAL_GAP_PX = 4
    private const val PARAGRAPH_GAP_FACTOR = 0.18f
    private const val PARAGRAPH_INDENT_FACTOR = 0.6f
    private const val PARAGRAPH_OUTDENT_FACTOR = 0.35f
    private const val MIN_HORIZONTAL_OVERLAP = 0.35f
    private const val CENTER_DISTANCE_FACTOR = 2.0f
    private const val MAX_HEIGHT_RATIO = 1.35f

    fun segment(
        lines: List<OcrLine>,
        @Suppress("UNUSED_PARAMETER") imageWidth: Int = 0,
        @Suppress("UNUSED_PARAMETER") imageHeight: Int = 0,
    ): List<OcrBlock> {
        if (lines.isEmpty()) return emptyList()

        val sorted = lines.sortedWith(compareBy({ it.bbox.top }, { it.bbox.left }))
        val parent = IntArray(sorted.size) { it }

        fun find(index: Int): Int {
            var current = index
            while (parent[current] != current) {
                parent[current] = parent[parent[current]]
                current = parent[current]
            }
            return current
        }

        fun union(a: Int, b: Int) {
            val rootA = find(a)
            val rootB = find(b)
            if (rootA != rootB) parent[rootB] = rootA
        }

        for (index in sorted.indices) {
            val previous = findPreviousCompatible(sorted, index) ?: continue
            val next = findNextCompatible(sorted, index)
            if (startsNewParagraph(sorted[previous], sorted[index], next?.let { sorted[it] })) {
                continue
            }
            union(previous, index)
        }

        val groups = linkedMapOf<Int, MutableList<OcrLine>>()
        sorted.forEachIndexed { index, line ->
            groups.getOrPut(find(index)) { mutableListOf() } += line
        }

        return groups.values
            .map { group ->
                val ordered = group.sortedWith(compareBy({ it.bbox.top }, { it.bbox.left }))
                val type = if (ordered.size == 1) BlockType.LINE else BlockType.PARAGRAPH
                OcrBlock.fromLines(ordered, type)
            }
            .sortedWith(compareBy({ it.bbox.top }, { it.bbox.left }))
    }

    /**
     * Finds the nearest earlier line that belongs to the same visual column and is close enough
     * to be part of the same block. Lines from other columns are skipped.
     */
    private fun findPreviousCompatible(sorted: List<OcrLine>, index: Int): Int? {
        for (candidate in index - 1 downTo 0) {
            if (areCompatible(sorted[candidate], sorted[index])) return candidate
        }
        return null
    }

    /** Finds the next line in the same column, used to detect the outdented continuation. */
    private fun findNextCompatible(sorted: List<OcrLine>, index: Int): Int? {
        for (candidate in index + 1 until sorted.size) {
            if (areCompatible(sorted[index], sorted[candidate])) return candidate
        }
        return null
    }

    /**
     * A paragraph starts when the line is indented relative to the previous line and either the
     * gap is larger than normal line spacing, or the following line outdents back to the previous
     * line's left edge. The second signal is needed on scanned pages where paragraph gaps are tiny.
     */
    private fun startsNewParagraph(previous: OcrLine, current: OcrLine, next: OcrLine?): Boolean {
        val previousBox = previous.bbox
        val currentBox = current.bbox
        val maxHeight = maxOf(previousBox.height, currentBox.height)
        val indent = currentBox.left - previousBox.left
        if (indent <= maxHeight * PARAGRAPH_INDENT_FACTOR) return false

        val gap = previousBox.verticalGap(currentBox)
        if (gap > maxHeight * PARAGRAPH_GAP_FACTOR) return true

        if (next == null) return false
        return kotlin.math.abs(next.bbox.left - previousBox.left) <=
            maxHeight * PARAGRAPH_OUTDENT_FACTOR
    }

    private fun areCompatible(a: OcrLine, b: OcrLine): Boolean {
        val aBox = a.bbox
        val bBox = b.bbox
        if (aBox.width <= 0 || aBox.height <= 0 || bBox.width <= 0 || bBox.height <= 0) return false

        val maxHeight = maxOf(aBox.height, bBox.height)
        val minHeight = minOf(aBox.height, bBox.height)
        if (maxHeight.toFloat() / minHeight > MAX_HEIGHT_RATIO) return false

        val gap = aBox.verticalGap(bBox)
        val maxGap = maxHeight * MAX_VERTICAL_GAP_FACTOR + MAX_VERTICAL_GAP_PX
        if (gap > maxGap) return false

        return aBox.horizontalOverlapRatio(bBox) >= MIN_HORIZONTAL_OVERLAP ||
            aBox.centerDistance(bBox) <= maxHeight * CENTER_DISTANCE_FACTOR
    }
}
