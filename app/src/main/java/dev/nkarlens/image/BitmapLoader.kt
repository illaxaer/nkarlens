package dev.nkarlens.image

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import java.io.File
import java.io.IOException
import java.io.InputStream

/**
 * Decodes a gallery/camera URI with EXIF orientation applied and a bounded resolution.
 *
 * Sampled decode (powers of two) followed by an exact bilinear downscale so the long side
 * is at most [maxDimension]. Replaces the old two-step (sampled + ImagePreprocessor) path.
 */
class BitmapLoader(private val contentResolver: ContentResolver) {

    companion object {
        const val DEFAULT_MAX_DIMENSION = 4096

        fun targetDimensions(width: Int, height: Int, maxDimension: Int): Pair<Int, Int> {
            val longSide = maxOf(width, height)
            if (longSide <= maxDimension) return Pair(width, height)
            val newWidth = maxOf(1, width * maxDimension / longSide)
            val newHeight = maxOf(1, height * maxDimension / longSide)
            return Pair(newWidth, newHeight)
        }
    }

    fun load(uri: Uri, maxDimension: Int = DEFAULT_MAX_DIMENSION): Bitmap {
        var bound = maxDimension
        while (true) {
            try {
                return decode(uri, bound)
            } catch (oom: OutOfMemoryError) {
                val next = maxOf(512, bound * 2 / 3)
                if (next >= bound) throw oom
                bound = next
            }
        }
    }

    private fun decode(uri: Uri, maxDimension: Int): Bitmap {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        openStream(uri).use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            throw IOException("Не удалось прочитать размеры изображения")
        }

        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxDimension) {
            sample *= 2
        }

        val options = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val decoded = openStream(uri).use { BitmapFactory.decodeStream(it, null, options) }
            ?: throw IOException("Не удалось декодировать изображение")

        val orientation = runCatching {
            openStream(uri).use {
                ExifInterface(it).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL,
                )
            }
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

        val oriented = applyOrientation(decoded, orientation)
        val (tw, th) = targetDimensions(oriented.width, oriented.height, maxDimension)
        if (tw == oriented.width && th == oriented.height) return oriented
        val scaled = Bitmap.createScaledBitmap(oriented, tw, th, true)
        if (scaled !== oriented) oriented.recycle()
        return scaled
    }

    private fun openStream(uri: Uri): InputStream =
        if (uri.scheme == "file") {
            val path = uri.path ?: throw IOException("Некорректный file URI: $uri")
            File(path).inputStream()
        } else {
            contentResolver.openInputStream(uri)
                ?: throw IOException("Не удалось открыть URI: $uri")
        }

    private fun applyOrientation(bitmap: Bitmap, orientation: Int): Bitmap {
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrix.postRotate(90f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrix.postRotate(270f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            else -> return bitmap
        }
        if (matrix.isIdentity) return bitmap
        val rotated = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        if (rotated !== bitmap) bitmap.recycle()
        return rotated
    }
}
