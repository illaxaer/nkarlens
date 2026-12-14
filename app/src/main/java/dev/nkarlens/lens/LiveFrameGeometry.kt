package dev.nkarlens.lens

/** A centered crop rectangle in source-image pixels. */
data class CropRect(
    val left: Int,
    val top: Int,
    val width: Int,
    val height: Int,
)

/**
 * Keeps [aspectWidth]:[aspectHeight] by cropping the longer source side.
 * The crop is centered, so the live frame keeps the middle of the photo.
 */
fun centerCropRect(
    srcWidth: Int,
    srcHeight: Int,
    aspectWidth: Int = 3,
    aspectHeight: Int = 4,
): CropRect {
    require(srcWidth > 0 && srcHeight > 0) { "Image must have positive dimensions" }
    require(aspectWidth > 0 && aspectHeight > 0) { "Aspect must be positive" }

    return if (srcWidth * aspectHeight > srcHeight * aspectWidth) {
        val width = srcHeight * aspectWidth / aspectHeight
        CropRect(
            left = (srcWidth - width) / 2,
            top = 0,
            width = width,
            height = srcHeight,
        )
    } else {
        val height = srcWidth * aspectHeight / aspectWidth
        CropRect(
            left = 0,
            top = (srcHeight - height) / 2,
            width = srcWidth,
            height = height,
        )
    }
}
