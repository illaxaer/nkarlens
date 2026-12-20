package dev.nkarlens.ocr

/**
 * One connected high-confidence text component from the det probability map.
 * [points] holds flat (x, y) pairs in source-bitmap pixel coordinates, subsampled
 * to a bounded number of points; [area] is the full component pixel count.
 * Kept free of Android classes so auto perspective detection is JVM-testable.
 */
data class TextComponent(
    val bbox: BoundingBox,
    val points: FloatArray,
    val area: Int,
    val meanProb: Float,
) {
    val pointCount: Int get() = points.size / 2
}

/** Result of a single det pass: raw text boxes plus their component geometry. */
data class DetectedLayout(
    val boxes: List<BoundingBox> = emptyList(),
    val components: List<TextComponent> = emptyList(),
)
