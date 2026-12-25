package dev.nkarlens.ocr.paddle

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.graphics.Bitmap
import android.os.SystemClock
import dev.nkarlens.common.AppLog
import dev.nkarlens.common.CloseableGate
import dev.nkarlens.ocr.BoundingBox
import dev.nkarlens.ocr.BlockSegmenter
import dev.nkarlens.ocr.CropRotator
import dev.nkarlens.ocr.DetectedLayout
import dev.nkarlens.ocr.OcrConfig
import dev.nkarlens.ocr.OcrProbe
import dev.nkarlens.ocr.OcrEngine
import dev.nkarlens.ocr.OcrLine
import dev.nkarlens.ocr.OcrProgress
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

    override fun recognize(bitmap: Bitmap, config: OcrConfig): OcrResult {
        val (result, perfLog) = gate.enter { synchronized(lock) { recognizeLocked(bitmap, config, null, null) } }
        AppLog.i("OcrPerf", perfLog)
        return result
    }

    override fun recognize(bitmap: Bitmap, config: OcrConfig, precomputedBoxes: List<BoundingBox>): OcrResult {
        val (result, perfLog) = gate.enter { synchronized(lock) { recognizeLocked(bitmap, config, precomputedBoxes, null) } }
        AppLog.i("OcrPerf", perfLog)
        return result
    }

    override fun recognize(
        bitmap: Bitmap,
        config: OcrConfig,
        onProgress: (OcrProgress) -> Unit,
    ): OcrResult {
        val (result, perfLog) = gate.enter {
            synchronized(lock) { recognizeLocked(bitmap, config, null, onProgress) }
        }
        AppLog.i("OcrPerf", perfLog)
        return result
    }

    private fun recognizeLocked(
        bitmap: Bitmap,
        config: OcrConfig,
        precomputedBoxes: List<BoundingBox>?,
        onProgress: ((OcrProgress) -> Unit)?,
    ): Pair<OcrResult, String> {
        ensureSessions()
        val started = System.currentTimeMillis()
        val wallStart = SystemClock.elapsedRealtime()
        val w = bitmap.width
        val h = bitmap.height
        val pixels = IntArray(w * h)
        if (w > 0 && h > 0) bitmap.getPixels(pixels, 0, w, 0, 0, w, h)

        val e = env!!

        val detStart = SystemClock.elapsedRealtime()
        val rawBoxes = precomputedBoxes ?: detectBoxesInternal(pixels, w, h, config)
        val detMs = SystemClock.elapsedRealtime() - detStart

        val mergeStart = SystemClock.elapsedRealtime()
        val boxes = BoxMerger.merge(rawBoxes, w.coerceAtLeast(1), h.coerceAtLeast(1))
        val mergeMs = SystemClock.elapsedRealtime() - mergeStart

        if (boxes.isNotEmpty()) {
            onProgress?.invoke(OcrProgress.Detected(boxes.size, detMs))
        }

        val sorted = boxes.sortedWith(readingOrderComparator())

        val recStart = SystemClock.elapsedRealtime()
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
                        onProgress?.invoke(OcrProgress.LineRecognized(decoded.text))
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
        val recMs = SystemClock.elapsedRealtime() - recStart
        val totalMs = SystemClock.elapsedRealtime() - wallStart
        // F9.4: build the log message here but return it to the caller for logging
        // AFTER the synchronized block exits (so the critical section is not held during I/O).
        val perfLog = "det=${detMs}ms merge=${mergeMs}ms rec=${recMs}ms total=${totalMs}ms " +
            "rawBoxes=${rawBoxes.size} boxes=${boxes.size} lines=${lines.size} " +
            "${w}x${h}"
        return Pair(OcrResult(
            lines = processed,
            blocks = blocks,
            engineName = name,
            elapsedMs = System.currentTimeMillis() - started,
            imageWidth = w,
            imageHeight = h,
            detBoxes = rawBoxes,
        ), perfLog)
    }

    override fun detectBoxes(bitmap: Bitmap, config: OcrConfig): List<BoundingBox> =
        gate.enter { synchronized(lock) { detectBoxesLocked(bitmap, config) } }

    override fun detectLayout(bitmap: Bitmap, config: OcrConfig): DetectedLayout =
        gate.enter { synchronized(lock) { detectLayoutLocked(bitmap, config) } }

    private fun detectBoxesLocked(bitmap: Bitmap, config: OcrConfig): List<BoundingBox> {
        ensureSessions()
        val w = bitmap.width
        val h = bitmap.height
        val pixels = IntArray(w * h)
        if (w > 0 && h > 0) bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
        return detectBoxesInternal(pixels, w, h, config)
    }

    private fun detectLayoutLocked(bitmap: Bitmap, config: OcrConfig): DetectedLayout {
        ensureSessions()
        val w = bitmap.width
        val h = bitmap.height
        val pixels = IntArray(w * h)
        if (w > 0 && h > 0) bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
        val run = runDet(pixels, w, h, config)
        return DetPostprocess.processLayout(run.probMap, run.mapWidth, run.mapHeight, w, h)
    }

    private class DetRun(val probMap: FloatArray, val mapWidth: Int, val mapHeight: Int)

    private fun runDet(pixels: IntArray, w: Int, h: Int, config: OcrConfig): DetRun {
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
        return DetRun(probMap, detInput.width, detInput.height)
    }

    /**
     * Shared det-only path: DetPreprocess → ORT det run → DetPostprocess.process →
     * raw det boxes in the original bitmap's pixel coordinates.
     */
    private fun detectBoxesInternal(
        pixels: IntArray,
        w: Int,
        h: Int,
        config: OcrConfig,
    ): List<BoundingBox> {
        val run = runDet(pixels, w, h, config)
        return DetPostprocess.process(run.probMap, run.mapWidth, run.mapHeight, w, h)
    }

    override fun probeConfidence(bitmap: Bitmap, box: BoundingBox, rotationDegrees: Int): Float =
        probe(bitmap, box, rotationDegrees).confidence

    override fun probe(bitmap: Bitmap, box: BoundingBox, rotationDegrees: Int): OcrProbe =
        gate.enter { synchronized(lock) { probeLocked(bitmap, box, rotationDegrees) } }

    private fun probeLocked(bitmap: Bitmap, box: BoundingBox, rotationDegrees: Int): OcrProbe {
        ensureSessions()
        val empty = OcrProbe(0f, 0)
        val w = bitmap.width
        val h = bitmap.height
        if (w <= 0 || h <= 0) return empty

        // Clamp box to bitmap bounds.
        val left = box.left.coerceIn(0, w)
        val top = box.top.coerceIn(0, h)
        val right = box.right.coerceIn(0, w)
        val bottom = box.bottom.coerceIn(0, h)
        val cw = right - left
        val ch = bottom - top
        if (cw <= 0 || ch <= 0) return empty

        val cropPixels = IntArray(cw * ch)
        bitmap.getPixels(cropPixels, 0, cw, left, top, cw, ch)
        if (cropPixels.isEmpty()) return empty

        // Rotate the crop by rotationDegrees (0/90/180/270 CW).
        val (rotatedPixels, rotatedW, rotatedH) = CropRotator.rotate(cropPixels, cw, ch, rotationDegrees)

        // Preprocess WITHOUT auto-rotate to avoid double-rotation hazard:
        // the probe path rotates the crop explicitly by rotationDegrees, so the
        // built-in tall-crop auto-rotate would over-rotate.
        val recInput = RecPreprocess.preprocessLine(rotatedPixels, rotatedW, rotatedH, autoRotate = false) ?: return empty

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
                    if (timesteps <= 0 || classes <= 0) return empty
                    val logits = FloatArray(timesteps * classes)
                    recBuf.get(logits)
                    val decoded = (decoder!!).decode(logits, timesteps)
                    if (decoded.text.isEmpty()) return empty
                    val chars = decoded.text.count { !it.isWhitespace() }
                    return OcrProbe(decoded.confidence.toFloat(), chars)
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