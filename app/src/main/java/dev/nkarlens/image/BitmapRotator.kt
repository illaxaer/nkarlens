package dev.nkarlens.image

import android.graphics.Bitmap
import android.graphics.Matrix

/**
 * Rotates a bitmap by 0/90/180/270 degrees clockwise.
 * 0 (or 360) returns the same instance; other angles create a new bitmap via Matrix.
 */
object BitmapRotator {

    /**
     * Validates and normalizes a rotation angle to {0, 90, 180, 270}.
     * @throws IllegalArgumentException if the normalized value is not in the set.
     */
    internal fun normalizeDegrees(degrees: Int): Int {
        val normalized = ((degrees % 360) + 360) % 360
        require(normalized in listOf(0, 90, 180, 270)) {
            "degrees must be 0, 90, 180, or 270 (got $degrees)"
        }
        return normalized
    }

    fun rotate(bitmap: Bitmap, degrees: Int): Bitmap {
        val normalized = normalizeDegrees(degrees)
        if (normalized == 0) return bitmap
        val matrix = Matrix().apply { postRotate(normalized.toFloat()) }
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    }
}
