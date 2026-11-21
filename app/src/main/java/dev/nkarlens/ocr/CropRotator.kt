package dev.nkarlens.ocr

/**
 * Pure pixel-rotation math for OCR crop preprocessing.
 *
 * Extracted from PaddleOcrEngine.rotateCrop so the rotation logic can be
 * unit-tested on the JVM without Bitmap or ORT dependencies.
 *
 * Used by probeConfidence to rotate a crop by an explicit angle before
 * passing it to RecPreprocess.preprocessLine(autoRotate = false), which
 * suppresses the built-in tall-crop auto-rotate to avoid double-rotation.
 */
internal object CropRotator {

    /**
     * Rotate a pixel array by the given angle (clockwise).
     *
     * @param pixels Source pixel array in row-major order (ARGB or RGB).
     * @param width Source width in pixels.
     * @param height Source height in pixels.
     * @param degrees Rotation angle in degrees clockwise. Must be 0, 90, 180, or 270.
     * @return Triple of (rotated pixels, new width, new height).
     */
    fun rotate(pixels: IntArray, width: Int, height: Int, degrees: Int): Triple<IntArray, Int, Int> {
        require(degrees in 0..270 && degrees % 90 == 0) {
            "degrees must be 0, 90, 180, or 270; got $degrees"
        }
        return when (degrees) {
            0 -> Triple(pixels, width, height)
            90 -> {
                // 90° CW: (x, y) -> (height-1-y, x)
                val out = IntArray(width * height)
                for (y in 0 until height) {
                    for (x in 0 until width) {
                        out[x * height + (height - 1 - y)] = pixels[y * width + x]
                    }
                }
                Triple(out, height, width)
            }
            180 -> {
                // 180°: (x, y) -> (width-1-x, height-1-y)
                val out = IntArray(width * height)
                for (y in 0 until height) {
                    for (x in 0 until width) {
                        out[(height - 1 - y) * width + (width - 1 - x)] = pixels[y * width + x]
                    }
                }
                Triple(out, width, height)
            }
            270 -> {
                // 270° CW (= 90° CCW): (x, y) -> (y, width-1-x)
                val out = IntArray(width * height)
                for (y in 0 until height) {
                    for (x in 0 until width) {
                        out[(width - 1 - x) * height + y] = pixels[y * width + x]
                    }
                }
                Triple(out, height, width)
            }
            else -> error("unreachable: degrees validated to be in {0, 90, 180, 270}")
        }
    }
}
