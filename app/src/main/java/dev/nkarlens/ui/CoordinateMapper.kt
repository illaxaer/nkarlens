package dev.nkarlens.ui

import dev.nkarlens.ocr.BoundingBox
import kotlin.math.max

/**
 * An axis-aligned rectangle in view coordinates, produced by [Transform.mapBox].
 */
data class MappedRect(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
)

/**
 * A pure image→view coordinate transform: view point = image point · [scale] + offset.
 *
 * Kept free of Android classes so the geometry can be unit-tested on the JVM.
 */
data class Transform(
    val scale: Float,
    val dx: Float,
    val dy: Float,
) {
    /** Maps an image-space box to view space by transforming all four edges. */
    fun mapBox(box: BoundingBox): MappedRect = MappedRect(
        left = box.left * scale + dx,
        top = box.top * scale + dy,
        right = box.right * scale + dx,
        bottom = box.bottom * scale + dy,
    )

    /** Maps an image-space point to view space. */
    fun mapPoint(x: Float, y: Float): Pair<Float, Float> = Pair(x * scale + dx, y * scale + dy)

    /** Inverse of [mapPoint]: maps a view-space point back to image space. */
    fun unmapPoint(x: Float, y: Float): Pair<Float, Float> =
        Pair((x - dx) / scale, (y - dy) / scale)
}

/**
 * Computes the [Transform] between a (pre-rotated upright) image and the view showing it.
 *
 * FIT scales with `min(view/image)` so the whole image is visible (letterbox bars);
 * FILL scales with `max(view/image)` so the image covers the view (edges cropped).
 * In both cases the mapped image is centered: dx = (viewW − imageW·scale)/2, dy likewise.
 */
object CoordinateMapper {

    /** Whole image visible inside the view, centered with letterbox bars. */
    fun fitTransform(imageW: Int, imageH: Int, viewW: Int, viewH: Int): Transform =
        transformOf(imageW, imageH, viewW, viewH, Float::coerceAtMost)

    /** Image covers the view, centered; edges outside the view are cropped. */
    fun fillTransform(imageW: Int, imageH: Int, viewW: Int, viewH: Int): Transform =
        transformOf(imageW, imageH, viewW, viewH, Float::coerceAtLeast)

    /**
     * Image covers the view with `max` scale, centered horizontally, and pinned to the top edge
     * (dy = 0): the bottom of a portrait crop, not the middle, is what is cropped away.
     */
    fun coverTopTransform(imageW: Int, imageH: Int, viewW: Int, viewH: Int): Transform {
        val scale = max(viewW.toFloat() / imageW, viewH.toFloat() / imageH)
        return Transform(
            scale = scale,
            dx = (viewW - imageW * scale) / 2f,
            dy = 0f,
        )
    }

    private fun transformOf(
        imageW: Int,
        imageH: Int,
        viewW: Int,
        viewH: Int,
        pick: Float.(Float) -> Float,
    ): Transform {
        val scale = pick(viewW.toFloat() / imageW, viewH.toFloat() / imageH)
        return Transform(
            scale = scale,
            dx = (viewW - imageW * scale) / 2f,
            dy = (viewH - imageH * scale) / 2f,
        )
    }
}
