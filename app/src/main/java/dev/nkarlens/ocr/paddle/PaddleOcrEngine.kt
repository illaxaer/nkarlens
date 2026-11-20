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
        env = e
        val opts = OrtSession.SessionOptions().apply {
            setIntraOpNumThreads(2)
            setInterOpNumThreads(1)
        }
        detSession = e.createSession(assets.detModel(), opts)
        recSession = e.createSession(assets.recModel(), opts)
        decoder = CtcDecoder(assets.dict())
        opts.close()
    }

    override fun recognize(bitmap: Bitmap, config: OcrConfig): OcrResult =
        gate.enter { synchronized(lock) { recognizeLocked(bitmap, config) } }

    private fun recognizeLocked(bitmap: Bitmap, config: OcrConfig): OcrResult {
        ensureSessions()
        val started = System.currentTimeMillis()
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
        val detResult = detSession!!.run(mapOf("x" to detTensor))
        val detOut = detResult.get(0) as OnnxTensor
        val probMap = FloatArray(detInput.width * detInput.height)
        val detBuf = detOut.floatBuffer
        detBuf.rewind()
        detBuf.get(probMap)
        detTensor.close()
        detOut.close()
        detResult.close()

        val boxesMap = DetPostprocess.process(probMap, detInput.width, detInput.height, w, h)

        fun iround(v: Double): Int =
            if (v >= 0) kotlin.math.floor(v + 0.5).toInt() else -kotlin.math.floor(-v + 0.5).toInt()

        val sorted = boxesMap.sortedWith(compareBy(
            { iround(it.centerY.toDouble() / BAND_HEIGHT) },
            { it.centerX },
        ))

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
            val recResult = recSession!!.run(mapOf("x" to recTensor))
            val recOut = recResult.get(0) as OnnxTensor
            val recBuf = recOut.floatBuffer
            recBuf.rewind()
            val shape = recOut.info.shape
            val timesteps = if (shape.size >= 2) shape[1].toInt() else 0
            val classes = if (shape.size >= 3) shape[2].toInt() else 0
            if (timesteps <= 0 || classes <= 0) {
                recTensor.close(); recOut.close(); recResult.close(); continue
            }
            val logits = FloatArray(timesteps * classes)
            recBuf.get(logits)
            val decoded = (decoder!!).decode(logits, timesteps)
            recTensor.close()
            recOut.close()
            recResult.close()
            if (decoded.text.isEmpty()) continue
            if (decoded.confidence < 50) continue
            val words = synthesizeWords(decoded.text, box, decoded.confidence)
            lines += OcrLine(decoded.text, decoded.confidence, box, words)
        }

        val blocks = BlockSegmenter.segment(lines, w.coerceAtLeast(1), h.coerceAtLeast(1))
        return OcrResult(
            lines = lines,
            blocks = blocks,
            engineName = name,
            elapsedMs = System.currentTimeMillis() - started,
            imageWidth = w,
            imageHeight = h,
        )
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

        fun synthesizeWords(text: String, bbox: BoundingBox, confidence: Int): List<OcrWord> {
            val words = text.split(Regex("\\s+")).filter { it.isNotEmpty() }
            if (words.isEmpty()) return emptyList()
            if (words.size == 1) return listOf(OcrWord(words[0], confidence, bbox))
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
                val box = BoundingBox(cursor, bbox.top, cursor + widths[i], bbox.bottom)
                result.add(OcrWord(words[i], confidence, box))
                cursor += widths[i] + if (i < words.size - 1) gap else 0
            }
            return result
        }
    }
}