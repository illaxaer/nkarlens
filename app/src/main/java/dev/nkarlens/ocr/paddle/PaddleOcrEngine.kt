package dev.nkarlens.ocr.paddle

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.graphics.Bitmap
import dev.nkarlens.common.CloseableGate
import dev.nkarlens.ocr.BoundingBox
import dev.nkarlens.ocr.BlockSegmenter
import dev.nkarlens.ocr.OcrConfig
import dev.nkarlens.ocr.OcrEngine
import dev.nkarlens.ocr.OcrLine
import dev.nkarlens.ocr.OcrResult
import dev.nkarlens.ocr.OcrWord
import java.nio.FloatBuffer

class PaddleOcrEngine(private val context: Context) : OcrEngine {

    override val name: String = "Paddle (PP-OCRv5 + Calfa tiny)"

    private val assets = OcrModelAssets(context)
    private val gate = CloseableGate("OCR engine")
    private val lock = Any()

    private var env: OrtEnvironment? = null
    private var detSession: OrtSession? = null
    private var recSession: OrtSession? = null
    private var decoder: CtcDecoder? = null

    override fun initialize() {
        gate.enter { synchronized(lock) { ensureSessions() } }
    }

    private fun ensureSessions() {
        if (detSession != null) return
        val e = OrtEnvironment.getEnvironment()
        val opts = OrtSession.SessionOptions().apply {
            setIntraOpNumThreads(2)
            setInterOpNumThreads(1)
        }
        // Create everything into locals first; publish the fields only after all
        // three resources succeed. On any failure the partially created session is
        // closed here and the fields stay null, so a retry starts from scratch
        // instead of tripping over the detSession != null guard with a null rec.
        var det: OrtSession? = null
        try {
            det = e.createSession(assets.detModel(), opts)
            val rec = e.createSession(assets.recModel(), opts)
            val dict = CtcDecoder(assets.dict())
            env = e
            detSession = det
            recSession = rec
            decoder = dict
            det = null // ownership transferred to the field
        } finally {
            det?.close()
            opts.close()
        }
    }

    override fun recognize(bitmap: Bitmap, config: OcrConfig): OcrResult =
        gate.enter { synchronized(lock) { recognizeLocked(bitmap, config, null) } }

    fun recognize(bitmap: Bitmap, config: OcrConfig, precomputedBoxes: List<BoundingBox>): OcrResult =
        gate.enter { synchronized(lock) { recognizeLocked(bitmap, config, precomputedBoxes) } }

    private fun recognizeLocked(
        bitmap: Bitmap,
        config: OcrConfig,
        precomputedBoxes: List<BoundingBox>?,
    ): OcrResult {
        ensureSessions()
        val started = System.currentTimeMillis()
        val w = bitmap.width
        val h = bitmap.height
        val pixels = IntArray(w * h)
        if (w > 0 && h > 0) bitmap.getPixels(pixels, 0, w, 0, 0, w, h)

        val e = env!!

        val rawBoxes: List<BoundingBox>
        if (precomputedBoxes != null) {
            rawBoxes = precomputedBoxes
        } else {
            val detInput = DetPreprocess.preprocess(pixels, w.coerceAtLeast(1), h.coerceAtLeast(1), config.detLongSide)
            val detTensor = OnnxTensor.createTensor(
                e,
                FloatBuffer.wrap(detInput.data),
                longArrayOf(1, 3, detInput.height.toLong(), detInput.width.toLong()),
            )
            val probMap: FloatArray
            try {
                val detResult = detSession!!.run(mapOf("x" to detTensor))
                try {
                    val detOut = detResult.get(0) as OnnxTensor
                    try {
                        val shape = detOut.info.shape
                        check(shape.size == 4 &&
                            shape[0] == 1L && shape[1] == 1L &&
                            shape[2] == detInput.height.toLong() &&
                            shape[3] == detInput.width.toLong()
                        ) {
                            "det output shape ${shape.joinToString()} does not match the " +
                                "${detInput.width}x${detInput.height} input; wrong or incompatible model?"
                        }
                        probMap = FloatArray(detInput.width * detInput.height)
                        val detBuf = detOut.floatBuffer
                        detBuf.rewind()
                        detBuf.get(probMap)
                    } finally {
                        detOut.close()
                    }
                } finally {
                    detResult.close()
                }
            } finally {
                detTensor.close()
            }
            rawBoxes = DetPostprocess.process(probMap, detInput.width, detInput.height, w, h)
        }
        val boxes = BoxMerger.merge(rawBoxes, w.coerceAtLeast(1), h.coerceAtLeast(1))

        val sorted = boxes.sortedWith(readingOrderComparator())

        val lines = mutableListOf<OcrLine>()
        for (box in sorted) {
            val cw = box.right - box.left
            val ch = box.bottom - box.top
            if (cw <= 0 || ch <= 0) continue
            val cropPixels = RecPreprocess.crop(pixels, w, h, box.left, box.top, cw, ch)
            val recInput = RecPreprocess.preprocessLine(cropPixels, cw, ch) ?: continue
            val recTensor = OnnxTensor.createTensor(
                e,
                FloatBuffer.wrap(recInput.data),
                longArrayOf(1, 3, recInput.height.toLong(), recInput.width.toLong()),
            )
            try {
                val recResult = recSession!!.run(mapOf("x" to recTensor))
                try {
                    val recOut = recResult.get(0) as OnnxTensor
                    try {
                        val recBuf = recOut.floatBuffer
                        recBuf.rewind()
                        val shape = recOut.info.shape
                        val timesteps = if (shape.size >= 2) shape[1].toInt() else 0
                        val classes = if (shape.size >= 3) shape[2].toInt() else 0
                        if (timesteps <= 0 || classes <= 0) continue
                        val logits = FloatArray(timesteps * classes)
                        recBuf.get(logits)
                        val decoded = (decoder!!).decode(logits, timesteps)
                        if (decoded.text.isEmpty()) continue
                        if (decoded.confidence < 50) continue
                        val words = synthesizeWords(decoded.text, box, decoded.confidence)
                        lines += OcrLine(decoded.text, decoded.confidence, box, words)
                    } finally {
                        recOut.close()
                    }
                } finally {
                    recResult.close()
                }
            } finally {
                recTensor.close()
            }
        }

        val processed = LinePostprocessor.postprocess(lines, w.coerceAtLeast(1), h.coerceAtLeast(1))
        val blocks = BlockSegmenter.segment(processed, w.coerceAtLeast(1), h.coerceAtLeast(1))
        return OcrResult(
            lines = processed,
            blocks = blocks,
            engineName = name,
            elapsedMs = System.currentTimeMillis() - started,
            imageWidth = w,
            imageHeight = h,
            detBoxes = rawBoxes,
        )
    }

    fun detectBoxes(bitmap: Bitmap, config: OcrConfig): List<BoundingBox> =
        gate.enter { synchronized(lock) { detectBoxesLocked(bitmap, config) } }

    private fun detectBoxesLocked(bitmap: Bitmap, config: OcrConfig): List<BoundingBox> {
        ensureSessions()
        val w = bitmap.width
        val h = bitmap.height
        val pixels = IntArray(w * h)
        if (w > 0 && h > 0) bitmap.getPixels(pixels, 0, w, 0, 0, w, h)

        val detInput = DetPreprocess.preprocess(pixels, w.coerceAtLeast(1), h.coerceAtLeast(1), config.detLongSide)
        val e = env!!
        val detTensor = OnnxTensor.createTensor(
            e,
            FloatBuffer.wrap(detInput.data),
            longArrayOf(1, 3, detInput.height.toLong(), detInput.width.toLong()),
        )
        val probMap: FloatArray
        try {
            val detResult = detSession!!.run(mapOf("x" to detTensor))
            try {
                val detOut = detResult.get(0) as OnnxTensor
                try {
                    val shape = detOut.info.shape
                    check(shape.size == 4 &&
                        shape[0] == 1L && shape[1] == 1L &&
                        shape[2] == detInput.height.toLong() &&
                        shape[3] == detInput.width.toLong()
                    ) {
                        "det output shape ${shape.joinToString()} does not match the " +
                            "${detInput.width}x${detInput.height} input; wrong or incompatible model?"
                    }
                    probMap = FloatArray(detInput.width * detInput.height)
                    val detBuf = detOut.floatBuffer
                    detBuf.rewind()
                    detBuf.get(probMap)
                } finally {
                    detOut.close()
                }
            } finally {
                detResult.close()
            }
        } finally {
            detTensor.close()
        }
        return DetPostprocess.process(probMap, detInput.width, detInput.height, w, h)
    }

    fun probeConfidence(bitmap: Bitmap, box: BoundingBox, rotationDegrees: Int): Float =
        gate.enter { synchronized(lock) { probeConfidenceLocked(bitmap, box, rotationDegrees) } }

    private fun probeConfidenceLocked(bitmap: Bitmap, box: BoundingBox, rotationDegrees: Int): Float {
        ensureSessions()
        val w = bitmap.width
        val h = bitmap.height
        if (w <= 0 || h <= 0) return 0f

        // Clamp box to bitmap bounds.
        val left = box.left.coerceIn(0, w)
        val top = box.top.coerceIn(0, h)
        val right = box.right.coerceIn(0, w)
        val bottom = box.bottom.coerceIn(0, h)
        val cw = right - left
        val ch = bottom - top
        if (cw <= 0 || ch <= 0) return 0f

        val pixels = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
        val cropPixels = RecPreprocess.crop(pixels, w, h, left, top, cw, ch)
        if (cropPixels.isEmpty()) return 0f

        // Rotate the crop by rotationDegrees (0/90/180/270 CW).
        val (rotatedPixels, rotatedW, rotatedH) = rotateCrop(cropPixels, cw, ch, rotationDegrees)

        // Preprocess WITHOUT auto-rotate to avoid double-rotation hazard.
        // The brief says: "bypass preprocessLine's own auto-rotate for the probe path".
        val recInput = preprocessLineNoAutoRotate(rotatedPixels, rotatedW, rotatedH) ?: return 0f

        val e = env!!
        val recTensor = OnnxTensor.createTensor(
            e,
            FloatBuffer.wrap(recInput.data),
            longArrayOf(1, 3, recInput.height.toLong(), recInput.width.toLong()),
        )
        try {
            val recResult = recSession!!.run(mapOf("x" to recTensor))
            try {
                val recOut = recResult.get(0) as OnnxTensor
                try {
                    val recBuf = recOut.floatBuffer
                    recBuf.rewind()
                    val shape = recOut.info.shape
                    val timesteps = if (shape.size >= 2) shape[1].toInt() else 0
                    val classes = if (shape.size >= 3) shape[2].toInt() else 0
                    if (timesteps <= 0 || classes <= 0) return 0f
                    val logits = FloatArray(timesteps * classes)
                    recBuf.get(logits)
                    val decoded = (decoder!!).decode(logits, timesteps)
                    if (decoded.text.isEmpty()) return 0f
                    return decoded.confidence / 100f
                } finally {
                    recOut.close()
                }
            } finally {
                recResult.close()
            }
        } finally {
            recTensor.close()
        }
    }

    private fun rotateCrop(pixels: IntArray, width: Int, height: Int, degrees: Int): Triple<IntArray, Int, Int> {
        val normalized = ((degrees % 360) + 360) % 360
        return when (normalized) {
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
            else -> Triple(pixels, width, height)
        }
    }

    private fun preprocessLineNoAutoRotate(pixels: IntArray, width: Int, height: Int): TensorInput? {
        if (width <= 0 || height <= 0 || pixels.isEmpty()) return null
        val w = width
        val h = height
        val gray = IntArray(w * h)
        for (i in 0 until w * h) {
            val p = if (i < pixels.size) pixels[i] else 0
            val r = (p shr 16) and 0xFF
            val g = (p shr 8) and 0xFF
            val b = p and 0xFF
            gray[i] = (r * 299 + g * 587 + b * 114) / 1000
        }
        val targetWidth = (RecPreprocess.REC_HEIGHT * w + h - 1) / h
        if (targetWidth > RecPreprocess.REC_MAX_WIDTH) return null
        if (targetWidth <= 0) return null
        val resized = DetPreprocess.bilinearResizeChannel(gray, w, h, targetWidth, RecPreprocess.REC_HEIGHT)
        val data = FloatArray(3 * targetWidth * RecPreprocess.REC_HEIGHT)
        val plane = targetWidth * RecPreprocess.REC_HEIGHT
        for (i in 0 until plane) {
            val v = resized[i] / 255f
            val n = (v - 0.5f) / 0.5f
            data[0 * plane + i] = n
            data[1 * plane + i] = n
            data[2 * plane + i] = n
        }
        return TensorInput(data, targetWidth, RecPreprocess.REC_HEIGHT)
    }

    override fun close() {
        gate.close {
            synchronized(lock) {
                detSession?.close(); detSession = null
                recSession?.close(); recSession = null
                env = null
                decoder = null
            }
        }
    }

    companion object {
        const val BAND_HEIGHT = 40

        /** Half-up rounding, matching the desktop reference's `round`-based banding. */
        fun iround(v: Double): Int =
            if (v >= 0) kotlin.math.floor(v + 0.5).toInt() else -kotlin.math.floor(-v + 0.5).toInt()

        /**
         * Reading order for recognized lines: band of the vertical center
         * ([BAND_HEIGHT]-px bands), then left-to-right within a band.
         */
        fun readingOrderComparator(): Comparator<BoundingBox> = compareBy(
            { iround(it.centerY.toDouble() / BAND_HEIGHT) },
            { it.centerX },
        )

        fun synthesizeWords(text: String, bbox: BoundingBox, confidence: Int): List<OcrWord> {
            val words = text.split(Regex("\\s+")).filter { it.isNotEmpty() }
            if (words.isEmpty()) return emptyList()
            if (words.size == 1) return listOf(OcrWord(words[0], confidence, bbox))
            if (bbox.width <= 0) return words.map { OcrWord(it, confidence, bbox) }
            val totalChars = words.sumOf { it.length }
            if (totalChars <= 0) return words.map { OcrWord(it, confidence, bbox) }
            val gap = 1
            val available = bbox.width - (words.size - 1) * gap
            val widths = IntArray(words.size)
            var allocated = 0
            for (i in 0 until words.size - 1) {
                widths[i] = if (available > 0) available * words[i].length / totalChars else 1
                allocated += widths[i]
            }
            widths[words.size - 1] = if (available > 0) available - allocated else 1
            val result = mutableListOf<OcrWord>()
            var cursor = bbox.left
            for (i in words.indices) {
                // Contain every word inside the line box even when the proportional
                // widths overflow it (many words in a narrow bbox): clamp the cursor
                // to the last usable column and never emit a zero-width box.
                val left = cursor.coerceAtMost(bbox.right - 1).coerceAtLeast(bbox.left)
                val right = (left + widths[i]).coerceAtMost(bbox.right).coerceAtLeast(left + 1)
                result.add(OcrWord(words[i], confidence, BoundingBox(left, bbox.top, right, bbox.bottom)))
                cursor += widths[i] + if (i < words.size - 1) gap else 0
            }
            return result
        }
    }
}