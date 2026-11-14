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

        for (i in sorted.indices) {
            for (j in i + 1 until sorted.size) {
                if (shouldConnect(sorted[i], sorted[j])) union(i, j)
            }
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

    internal fun shouldConnect(a: OcrLine, b: OcrLine): Boolean {
        val aBox = a.bbox
        val bBox = b.bbox
        if (aBox.width <= 0 || aBox.height <= 0 || bBox.width <= 0 || bBox.height <= 0) return false

        val maxHeight = maxOf(aBox.height, bBox.height)
        val minHeight = minOf(aBox.height, bBox.height)
        if (maxHeight.toFloat() / minHeight > MAX_HEIGHT_RATIO) return false

        val gap = aBox.verticalGap(bBox)
        val maxGap = maxHeight * MAX_VERTICAL_GAP_FACTOR + MAX_VERTICAL_GAP_PX
        if (gap > maxGap) return false

        val upperLeft = if (aBox.top <= bBox.top) aBox.left else bBox.left
        val lowerLeft = if (aBox.top <= bBox.top) bBox.left else aBox.left
        if (gap > maxHeight * PARAGRAPH_GAP_FACTOR &&
            lowerLeft - upperLeft > maxHeight * PARAGRAPH_INDENT_FACTOR
        ) {
            return false
        }

        return aBox.horizontalOverlapRatio(bBox) >= MIN_HORIZONTAL_OVERLAP ||
            aBox.centerDistance(bBox) <= maxHeight * CENTER_DISTANCE_FACTOR
    }
}
