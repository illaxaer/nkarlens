package dev.nkarlens.image

import android.graphics.Bitmap

/**
 * Converts a photo to a black-and-white image using the recipe from the desktop benchmark:
 * downscale the long side to [DEFAULT_MAX_DIMENSION], convert to luminance, apply Otsu threshold.
 *
 * The result is a new bitmap; the caller owns it and must recycle it. The source is not recycled.
 */
object ImagePreprocessor {

    const val DEFAULT_MAX_DIMENSION = 1536

    fun preprocess(source: Bitmap, maxDimension: Int = DEFAULT_MAX_DIMENSION): Bitmap {
        val scaled = downscale(source, maxDimension)
        try {
            val width = scaled.width
            val height = scaled.height
            if (width <= 0 || height <= 0) {
                throw IllegalArgumentException("Bitmap has no pixels")
            }

            val pixels = IntArray(width * height)
            scaled.getPixels(pixels, 0, width, 0, 0, width, height)

            val luminance = IntArray(pixels.size)
            val histogram = IntArray(256)
            for (index in pixels.indices) {
                val color = pixels[index]
                val red = (color shr 16) and 0xFF
                val green = (color shr 8) and 0xFF
                val blue = color and 0xFF
                val gray = (red * 299 + green * 587 + blue * 114) / 1000
                luminance[index] = gray
                histogram[gray]++
            }

            val threshold = OtsuThreshold.compute(histogram, luminance.size)
            val output = IntArray(pixels.size)
            for (index in luminance.indices) {
                output[index] = if (luminance[index] <= threshold) {
                    0xFF000000.toInt()
                } else {
                    0xFFFFFFFF.toInt()
                }
            }

            return Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply {
                setPixels(output, 0, width, 0, 0, width, height)
            }
        } finally {
            if (scaled !== source) scaled.recycle()
        }
    }

    private fun downscale(source: Bitmap, maxDimension: Int): Bitmap {
        val longSide = maxOf(source.width, source.height)
        if (longSide <= maxDimension) return source

        val ratio = maxDimension.toFloat() / longSide
        val width = (source.width * ratio).toInt().coerceAtLeast(1)
        val height = (source.height * ratio).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(source, width, height, true)
    }
}
