package dev.nkarlens.ocr.paddle

object RecPreprocess {

    const val REC_HEIGHT = 48
    const val REC_MAX_WIDTH = 6000

    fun crop(pixels: IntArray, imageWidth: Int, imageHeight: Int, x: Int, y: Int, w: Int, h: Int): IntArray {
        var left = x.coerceIn(0, imageWidth)
        var right = (x + w).coerceIn(0, imageWidth)
        var top = y.coerceIn(0, imageHeight)
        var bottom = (y + h).coerceIn(0, imageHeight)
        if (right <= left || bottom <= top) return IntArray(0)
        val cw = right - left
        val ch = bottom - top
        val out = IntArray(cw * ch)
        for (yy in top until bottom) {
            System.arraycopy(pixels, yy * imageWidth + left, out, (yy - top) * cw, cw)
        }
        return out
    }

    fun preprocessLine(pixels: IntArray, width: Int, height: Int): TensorInput? {
        if (width <= 0 || height <= 0 || pixels.isEmpty()) return null
        val gray = IntArray(width * height)
        for (i in 0 until width * height) {
            val p = if (i < pixels.size) pixels[i] else 0
            val r = (p shr 16) and 0xFF
            val g = (p shr 8) and 0xFF
            val b = p and 0xFF
            gray[i] = (r * 299 + g * 587 + b * 114) / 1000
        }
        val targetWidth = (REC_HEIGHT * width + height - 1) / height
        if (targetWidth > REC_MAX_WIDTH) return null
        if (targetWidth <= 0) return null
        val resized = DetPreprocess.bilinearResizeChannel(gray, width, height, targetWidth, REC_HEIGHT)
        val data = FloatArray(3 * targetWidth * REC_HEIGHT)
        val plane = targetWidth * REC_HEIGHT
        for (i in 0 until plane) {
            val v = resized[i] / 255f
            val n = (v - 0.5f) / 0.5f
            data[0 * plane + i] = n
            data[1 * plane + i] = n
            data[2 * plane + i] = n
        }
        return TensorInput(data, targetWidth, REC_HEIGHT)
    }
}