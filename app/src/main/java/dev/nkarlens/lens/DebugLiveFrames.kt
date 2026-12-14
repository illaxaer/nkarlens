package dev.nkarlens.lens

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect

/** Creates camera-shaped frames for the debug live-test runner. */
object DebugLiveFrames {
    /**
     * Center-crops [source] to 3:4 and scales it to [width]×[height], matching
     * the live analyzer's frame shape. Always returns a new bitmap; the caller
     * owns [source].
     */
    fun prepare(source: Bitmap, width: Int = 720, height: Int = 960): Bitmap {
        val crop = centerCropRect(source.width, source.height)
        val output = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        val paint = Paint(Paint.FILTER_BITMAP_FLAG)
        canvas.drawBitmap(
            source,
            Rect(crop.left, crop.top, crop.left + crop.width, crop.top + crop.height),
            Rect(0, 0, width, height),
            paint,
        )
        return output
    }

    /** Heavily blurs [bitmap] by scaling it down to 1/16 and back up. */
    fun blur(bitmap: Bitmap): Bitmap {
        val downWidth = (bitmap.width / 16).coerceAtLeast(1)
        val downHeight = (bitmap.height / 16).coerceAtLeast(1)
        val down = Bitmap.createScaledBitmap(bitmap, downWidth, downHeight, true)
        val up = Bitmap.createScaledBitmap(down, bitmap.width, bitmap.height, true)
        if (down !== bitmap && down !== up) down.recycle()
        return if (up === bitmap) bitmap.copy(Bitmap.Config.ARGB_8888, false) else up
    }
}
