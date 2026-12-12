package dev.nkarlens.ui

import dev.nkarlens.ocr.BoundingBox

/**
 * Geometry for the two Lens action buttons on a mapped block.
 *
 * The buttons sit on the block's top edge, right-aligned. Their radius is capped
 * by both the block width and height so a tiny block is not covered by controls
 * that are taller than the text it contains.
 */
data class OverlayButtonLayout(
    val radius: Float,
    val transcribeCx: Float,
    val transcribeCy: Float,
    val speakCx: Float,
    val speakCy: Float,
    val textSize: Float,
    val speakerScale: Float,
)

fun overlayButtonLayout(bbox: BoundingBox, density: Float): OverlayButtonLayout =
    overlayButtonLayout(
        left = bbox.left.toFloat(),
        top = bbox.top.toFloat(),
        right = bbox.right.toFloat(),
        bottom = bbox.bottom.toFloat(),
        density = density,
    )

fun overlayButtonLayout(rect: MappedRect, density: Float): OverlayButtonLayout =
    overlayButtonLayout(rect.left, rect.top, rect.right, rect.bottom, density)

private fun overlayButtonLayout(
    left: Float,
    top: Float,
    right: Float,
    bottom: Float,
    density: Float,
): OverlayButtonLayout {
    val width = right - left
    val height = bottom - top
    val radius = minOf(12f * density, height * 0.35f, width * 0.22f).coerceAtLeast(0f)
    val gap = minOf(4f * density, radius * 0.5f)
    val transcribeCx = right - radius
    val transcribeCy = top + radius
    return OverlayButtonLayout(
        radius = radius,
        transcribeCx = transcribeCx,
        transcribeCy = transcribeCy,
        speakCx = transcribeCx - 2f * radius - gap,
        speakCy = transcribeCy,
        textSize = minOf(14f * density, radius * 1.15f),
        speakerScale = radius * 0.7f,
    )
}
