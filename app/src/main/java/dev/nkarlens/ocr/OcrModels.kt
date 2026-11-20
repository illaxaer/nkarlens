package dev.nkarlens.ocr

/**
 * Axis-aligned rectangle in image pixel coordinates.
 *
 * Kept free of Android classes so the geometry and block grouping can be unit-tested on the JVM.
 */
data class BoundingBox(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
) {
    val width: Int get() = (right - left).coerceAtLeast(0)
    val height: Int get() = (bottom - top).coerceAtLeast(0)
    val centerX: Int get() = left + width / 2
    val centerY: Int get() = top + height / 2

    fun union(other: BoundingBox): BoundingBox = BoundingBox(
        left = minOf(left, other.left),
        top = minOf(top, other.top),
        right = maxOf(right, other.right),
        bottom = maxOf(bottom, other.bottom),
    )

    /** Zero when the boxes overlap vertically, otherwise the pixel distance between them. */
    fun verticalGap(other: BoundingBox): Int = when {
        other.top >= bottom -> other.top - bottom
        top >= other.bottom -> top - other.bottom
        else -> 0
    }

    fun horizontalOverlap(other: BoundingBox): Int =
        (minOf(right, other.right) - maxOf(left, other.left)).coerceAtLeast(0)

    /** Overlap relative to the narrower box, 0..1. */
    fun horizontalOverlapRatio(other: BoundingBox): Float {
        val narrower = minOf(width, other.width)
        return if (narrower <= 0) 0f else horizontalOverlap(other).toFloat() / narrower
    }

    fun centerDistance(other: BoundingBox): Float {
        val dx = (centerX - other.centerX).toFloat()
        val dy = (centerY - other.centerY).toFloat()
        return kotlin.math.sqrt(dx * dx + dy * dy)
    }

    companion object {
        fun of(left: Int, top: Int, width: Int, height: Int): BoundingBox =
            BoundingBox(left, top, left + width, top + height)
    }
}

data class OcrWord(
    val text: String,
    val confidence: Int,
    val bbox: BoundingBox,
)

data class OcrLine(
    val text: String,
    val confidence: Int,
    val bbox: BoundingBox,
    val words: List<OcrWord> = emptyList(),
) {
    companion object {
        fun fromWords(words: List<OcrWord>): OcrLine {
            require(words.isNotEmpty()) { "A line needs at least one word" }
            val text = words.joinToString(" ") { it.text }
            val confidence = (words.sumOf { it.confidence } / words.size).coerceIn(0, 100)
            val bbox = words.drop(1).fold(words.first().bbox) { acc, word -> acc.union(word.bbox) }
            return OcrLine(text, confidence, bbox, words)
        }
    }
}

enum class BlockType {
    HEADING,
    PARAGRAPH,
    COLUMN,
    LINE,
    UNKNOWN,
}

data class OcrBlock(
    val lines: List<OcrLine>,
    val bbox: BoundingBox,
    val type: BlockType,
    /** Set before translation when the block contains a detected proper noun. */
    val isProperNoun: Boolean = false,
) {
    val text: String get() = lines.joinToString("\n") { it.text }
    val confidence: Int
        get() = if (lines.isEmpty()) 0 else (lines.sumOf { it.confidence } / lines.size).coerceIn(0, 100)

    companion object {
        fun fromLines(lines: List<OcrLine>, type: BlockType = BlockType.PARAGRAPH): OcrBlock {
            require(lines.isNotEmpty()) { "A block needs at least one line" }
            val bbox = lines.drop(1).fold(lines.first().bbox) { acc, line -> acc.union(line.bbox) }
            return OcrBlock(lines, bbox, type)
        }
    }
}

enum class PageSegmentation {
    AUTO,
    SINGLE_COLUMN,
    SINGLE_BLOCK,
    SPARSE_TEXT,
}

data class OcrConfig(
    val pageSegmentation: PageSegmentation = PageSegmentation.AUTO,
    val userDefinedDpi: Int = 300,
    val detLongSide: Int = 960,
)

data class OcrResult(
    val lines: List<OcrLine> = emptyList(),
    val blocks: List<OcrBlock> = emptyList(),
    val engineName: String = "",
    val elapsedMs: Long = 0L,
    val imageWidth: Int = 0,
    val imageHeight: Int = 0,
)
