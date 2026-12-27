package dev.nkarlens.ocr.paddle

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OnnxJavaType
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtLoggingLevel
import ai.onnxruntime.OrtSession
import ai.onnxruntime.providers.NNAPIFlags
import android.content.Context
import android.graphics.Bitmap
import android.os.SystemClock
import dev.nkarlens.BuildConfig
import dev.nkarlens.common.AppLog
import dev.nkarlens.common.CloseableGate
import dev.nkarlens.common.OcrDebugConfig
import dev.nkarlens.common.OcrProfileDump
import org.json.JSONObject
import dev.nkarlens.ocr.BoundingBox
import dev.nkarlens.ocr.BlockSegmenter
import dev.nkarlens.ocr.CropRotator
import dev.nkarlens.ocr.DetectedLayout
import dev.nkarlens.ocr.OcrConfig
import dev.nkarlens.ocr.OcrEngine
import dev.nkarlens.ocr.OcrLine
import dev.nkarlens.ocr.OcrProgress
import dev.nkarlens.ocr.OcrResult
import dev.nkarlens.ocr.OcrWord
import org.json.JSONArray
import java.nio.ByteOrder
import java.nio.ByteBuffer
import java.util.EnumSet

class PaddleOcrEngine(private val context: Context) : OcrEngine {

    override val name: String = "Paddle (PP-OCRv5 + Calfa tiny)"

    private val assets = OcrModelAssets(context)
    private val gate = CloseableGate("OCR engine")
    private val lock = Any()

    private var env: OrtEnvironment? = null
    private var detSession: OrtSession? = null
    private var recSession: OrtSession? = null
    private var decoder: CtcDecoder? = null
    // Reusable direct buffers for zero-copy ORT input tensors (guarded by lock/gate).
    private var detTensorBuffer: ByteBuffer? = null
    private var recTensorBuffer: ByteBuffer? = null

    override fun initialize() {
        gate.enter { synchronized(lock) { ensureSessions() } }
    }

    /**
     * Wrap floats in a reusable direct ByteBuffer and create an ORT tensor
     * without ORT re-allocating/copying them again. The caller must close the
     * returned tensor before the next call with the same kind (0=det, 1=rec).
     */
    private fun createFloatTensor(
        e: OrtEnvironment,
        data: FloatArray,
        shape: LongArray,
        kind: Int,
    ): OnnxTensor {
        val bytes = data.size * 4
        var buffer = if (kind == 0) detTensorBuffer else recTensorBuffer
        if (buffer == null || buffer.capacity() < bytes) {
            buffer = ByteBuffer.allocateDirect(bytes).order(ByteOrder.nativeOrder())
            if (kind == 0) detTensorBuffer = buffer else recTensorBuffer = buffer
        }
        buffer.clear()
        buffer.limit(bytes)
        buffer.asFloatBuffer().put(data)
        buffer.position(0)
        return OnnxTensor.createTensor(e, buffer, shape, OnnxJavaType.FLOAT)
    }

    private fun createSessionOptions(isDet: Boolean): OrtSession.SessionOptions {
        val intra = if (isDet) {
            OcrDebugConfig.detIntraOpThreads ?: OcrDebugConfig.intraOpThreads
        } else {
            OcrDebugConfig.recIntraOpThreads ?: OcrDebugConfig.intraOpThreads
        }
        val inter = if (isDet) {
            OcrDebugConfig.detInterOpThreads ?: OcrDebugConfig.interOpThreads
        } else {
            OcrDebugConfig.recInterOpThreads ?: OcrDebugConfig.interOpThreads
        }
        return OrtSession.SessionOptions().apply {
            setIntraOpNumThreads(intra)
            setInterOpNumThreads(inter)
            OcrDebugConfig.cpuMemArena?.let { setCPUArenaAllocator(it) }
            OcrDebugConfig.memoryPattern?.let { setMemoryPatternOptimization(it) }
            OcrDebugConfig.optimizationLevel?.let {
                setOptimizationLevel(OrtSession.SessionOptions.OptLevel.valueOf(it))
            }
            OcrDebugConfig.executionMode?.let {
                setExecutionMode(OrtSession.SessionOptions.ExecutionMode.valueOf(it))
            }
            if (OcrDebugConfig.ortVerbose) {
                setSessionLogLevel(OrtLoggingLevel.ORT_LOGGING_LEVEL_VERBOSE)
                setSessionLogVerbosityLevel(1)
                setLoggerId(if (isDet) "nk-det" else "nk-rec")
            }
            val rawEp = OcrDebugConfig.executionProvider?.trim()?.lowercase().orEmpty()
            val ep = rawEp.substringBefore(':')
            val epFlags = rawEp.substringAfter(':', "")
            when (ep) {
                "", "cpu" -> {}
                "nnapi" -> {
                    val rawFlags = listOfNotNull(
                        OcrDebugConfig.nnapiFlags,
                        epFlags.takeIf { it.isNotEmpty() },
                    ).joinToString(",")
                    val flags = parseNnapiFlags(rawFlags)
                    if (flags.isEmpty()) addNnapi() else addNnapi(flags)
                }
                "xnnpack" -> addXnnpack(emptyMap())
                else -> throw IllegalArgumentException(
                    "unknown DEBUG_OCR_EP=${OcrDebugConfig.executionProvider}",
                )
            }
        }
    }

    private fun parseNnapiFlags(raw: String): EnumSet<NNAPIFlags> {
        val out = EnumSet.noneOf(NNAPIFlags::class.java)
        raw.split(',', ';', ' ')
            .map { it.trim().uppercase() }
            .filter { it.isNotEmpty() }
            .forEach { name ->
                try {
                    out.add(NNAPIFlags.valueOf(name))
                } catch (e: IllegalArgumentException) {
                    throw IllegalArgumentException("unknown DEBUG_OCR_NNAPI_FLAGS=$name", e)
                }
            }
        return out
    }

    private fun ortEnvironment(): OrtEnvironment =
        if (OcrDebugConfig.ortVerbose) {
            OrtEnvironment.getEnvironment(OrtLoggingLevel.ORT_LOGGING_LEVEL_VERBOSE)
        } else {
            OrtEnvironment.getEnvironment()
        }

    private fun ensureSessions() {
        if (detSession != null) return
        val debug = BuildConfig.DEBUG
        val totalStart = if (debug) SystemClock.elapsedRealtime() else 0L
        val e = ortEnvironment()
        if (debug) {
            AppLog.i(
                "OcrPerf",
                "ort env providers=${OrtEnvironment.getAvailableProviders()} " +
                    "ep=${OcrDebugConfig.executionProvider} flags=${OcrDebugConfig.nnapiFlags} " +
                    "verbose=${OcrDebugConfig.ortVerbose}",
            )
        }
        val detOpts = createSessionOptions(isDet = true)
        var recOpts: OrtSession.SessionOptions? = null
        var det: OrtSession? = null
        try {
            recOpts = createSessionOptions(isDet = false)
            // Create everything into locals first; publish the fields only after all
            // three resources succeed. On any failure the partially created session is
            // closed here and the fields stay null, so a retry starts from scratch
            // instead of tripping over the detSession != null guard with a null rec.
            val detStart = if (debug) SystemClock.elapsedRealtime() else 0L
            det = e.createSession(assets.detModel(), detOpts)
            val detCreateMs = if (debug) SystemClock.elapsedRealtime() - detStart else 0L
            val recStart = if (debug) SystemClock.elapsedRealtime() else 0L
            val rec = e.createSession(assets.recModel(), recOpts)
            val recCreateMs = if (debug) SystemClock.elapsedRealtime() - recStart else 0L
            val dict = CtcDecoder(assets.dict())
            env = e
            detSession = det
            recSession = rec
            decoder = dict
            det = null // ownership transferred to the field
            if (debug) {
                AppLog.i(
                    "OcrPerf",
                    "ort sessions detCreateMs=$detCreateMs recCreateMs=$recCreateMs " +
                        "totalMs=${SystemClock.elapsedRealtime() - totalStart}",
                )
            }
        } finally {
            det?.close()
            detOpts.close()
            recOpts?.close()
        }
    }

    override fun recognize(bitmap: Bitmap, config: OcrConfig): OcrResult {
        val (result, perfLog, stages) = gate.enter {
            synchronized(lock) { recognizeLocked(bitmap, config, null, null) }
        }
        AppLog.i("OcrPerf", perfLog)
        if (BuildConfig.DEBUG && stages != null) {
            OcrProfileDump.engine(context, result, stages, config.detLongSide, null)
        }
        return result
    }

    override fun recognize(bitmap: Bitmap, config: OcrConfig, precomputedBoxes: List<BoundingBox>): OcrResult {
        val (result, perfLog, stages) = gate.enter {
            synchronized(lock) { recognizeLocked(bitmap, config, precomputedBoxes, null) }
        }
        AppLog.i("OcrPerf", perfLog)
        if (BuildConfig.DEBUG && stages != null) {
            OcrProfileDump.engine(context, result, stages, config.detLongSide, precomputedBoxes.size)
        }
        return result
    }

    override fun recognize(
        bitmap: Bitmap,
        config: OcrConfig,
        onProgress: (OcrProgress) -> Unit,
    ): OcrResult {
        val (result, perfLog, stages) = gate.enter {
            synchronized(lock) { recognizeLocked(bitmap, config, null, onProgress) }
        }
        AppLog.i("OcrPerf", perfLog)
        if (BuildConfig.DEBUG && stages != null) {
            OcrProfileDump.engine(context, result, stages, config.detLongSide, null)
        }
        return result
    }

    private fun recognizeLocked(
        bitmap: Bitmap,
        config: OcrConfig,
        precomputedBoxes: List<BoundingBox>?,
        onProgress: ((OcrProgress) -> Unit)?,
    ): Triple<OcrResult, String, JSONObject?> {
        ensureSessions()
        val debug = BuildConfig.DEBUG
        val started = System.currentTimeMillis()
        val wallStart = SystemClock.elapsedRealtime()
        val w = bitmap.width
        val h = bitmap.height
        val getPxStart = if (debug) SystemClock.elapsedRealtime() else 0L
        val pixels = IntArray(w * h)
        if (w > 0 && h > 0) bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
        val getPxMs = if (debug) SystemClock.elapsedRealtime() - getPxStart else 0L

        val e = env!!

        val detStart = SystemClock.elapsedRealtime()
        var detPreMs = 0L
        var detTensorMs = 0L
        var detRunMs = 0L
        var detReadMs = 0L
        var detPostMs = 0L
        val rawBoxes: List<BoundingBox> = if (precomputedBoxes != null) {
            precomputedBoxes
        } else {
            val run = runDet(pixels, w, h, config)
            if (debug) {
                detPreMs = run.preMs
                detTensorMs = run.tensorMs
                detRunMs = run.runMs
                detReadMs = run.readMs
            }
            val postStart = if (debug) SystemClock.elapsedRealtime() else 0L
            val boxes = DetPostprocess.process(run.probMap, run.mapWidth, run.mapHeight, w, h)
            if (debug) detPostMs = SystemClock.elapsedRealtime() - postStart
            boxes
        }
        val detMs = SystemClock.elapsedRealtime() - detStart

        val mergeStart = SystemClock.elapsedRealtime()
        val boxes = BoxMerger.merge(rawBoxes, w.coerceAtLeast(1), h.coerceAtLeast(1))
        val mergeMs = SystemClock.elapsedRealtime() - mergeStart

        if (boxes.isNotEmpty()) {
            onProgress?.invoke(OcrProgress.Detected(boxes.size, detMs))
        }

        val sortStart = if (debug) SystemClock.elapsedRealtime() else 0L
        val sorted = boxes.sortedWith(readingOrderComparator())
        val sortMs = if (debug) SystemClock.elapsedRealtime() - sortStart else 0L

        val recStart = SystemClock.elapsedRealtime()
        var recPreMs = 0L
        var recTensorMs = 0L
        var recRunMs = 0L
        var recDecodeMs = 0L
        var recRuns = 0
        val lineStages = if (debug) JSONArray() else null
        val lines = mutableListOf<OcrLine>()
        for (box in sorted) {
            val cw = box.right - box.left
            val ch = box.bottom - box.top
            if (cw <= 0 || ch <= 0) continue
            val preStart = if (debug) SystemClock.elapsedRealtime() else 0L
            val cropPixels = RecPreprocess.crop(pixels, w, h, box.left, box.top, cw, ch)
            val recInput = RecPreprocess.preprocessLine(cropPixels, cw, ch)
            val linePreMs = if (debug) SystemClock.elapsedRealtime() - preStart else 0L
            if (debug) recPreMs += linePreMs
            if (recInput == null) continue
            val tensorStart = if (debug) SystemClock.elapsedRealtime() else 0L
            val recTensor = createFloatTensor(
                e,
                recInput.data,
                longArrayOf(1, 3, recInput.height.toLong(), recInput.width.toLong()),
                1,
            )
            val lineTensorMs = if (debug) SystemClock.elapsedRealtime() - tensorStart else 0L
            if (debug) recTensorMs += lineTensorMs
            val runStart = if (debug) SystemClock.elapsedRealtime() else 0L
            val recResult = recSession!!.run(mapOf("x" to recTensor))
            val lineRunMs = if (debug) SystemClock.elapsedRealtime() - runStart else 0L
            if (debug) {
                recRunMs += lineRunMs
                recRuns++
            }
            val decodeStart = if (debug) SystemClock.elapsedRealtime() else 0L
            try {
                val recOut = recResult.get(0) as OnnxTensor
                try {
                    val recBuf = recOut.floatBuffer
                    recBuf.rewind()
                    val shape = recOut.info.shape
                    val timesteps = if (shape.size >= 2) shape[1].toInt() else 0
                    val classes = if (shape.size >= 3) shape[2].toInt() else 0
                    if (timesteps > 0 && classes > 0) {
                        val logits = FloatArray(timesteps * classes)
                        recBuf.get(logits)
                        val decoded = (decoder!!).decode(logits, timesteps)
                        if (decoded.text.isNotEmpty() && decoded.confidence >= 50) {
                            val words = synthesizeWords(decoded.text, box, decoded.confidence)
                            lines += OcrLine(decoded.text, decoded.confidence, box, words)
                            onProgress?.invoke(OcrProgress.LineRecognized(decoded.text))
                        }
                    }
                } finally {
                    recOut.close()
                }
            } finally {
                recResult.close()
                recTensor.close()
            }
            val lineDecodeMs = if (debug) SystemClock.elapsedRealtime() - decodeStart else 0L
            if (debug) {
                recDecodeMs += lineDecodeMs
                lineStages?.put(
                    JSONObject()
                        .put("preMs", linePreMs)
                        .put("tensorMs", lineTensorMs)
                        .put("runMs", lineRunMs)
                        .put("decodeMs", lineDecodeMs)
                        .put("w", recInput.width)
                        .put("h", recInput.height),
                )
            }
        }
        val recMs = SystemClock.elapsedRealtime() - recStart

        val postStart = if (debug) SystemClock.elapsedRealtime() else 0L
        val processed = LinePostprocessor.postprocess(lines, w.coerceAtLeast(1), h.coerceAtLeast(1))
        val postMs = if (debug) SystemClock.elapsedRealtime() - postStart else 0L
        val segStart = if (debug) SystemClock.elapsedRealtime() else 0L
        val blocks = BlockSegmenter.segment(processed, w.coerceAtLeast(1), h.coerceAtLeast(1))
        val segMs = if (debug) SystemClock.elapsedRealtime() - segStart else 0L
        val totalMs = SystemClock.elapsedRealtime() - wallStart
        // Build the production log for release; detailed breakdown and those
        // timers are debug-only so release incurs no extra cost/noise.
        if (!debug) {
            val perfLog = "det=${detMs}ms merge=${mergeMs}ms rec=${recMs}ms total=${totalMs}ms " +
                "rawBoxes=${rawBoxes.size} boxes=${boxes.size} lines=${lines.size} ${w}x${h}"
            return Triple(OcrResult(
                lines = processed,
                blocks = blocks,
                engineName = name,
                elapsedMs = System.currentTimeMillis() - started,
                imageWidth = w,
                imageHeight = h,
                detBoxes = rawBoxes,
            ), perfLog, null)
        }
        val perfLog = "det=${detMs}ms merge=${mergeMs}ms rec=${recMs}ms total=${totalMs}ms " +
            "rawBoxes=${rawBoxes.size} boxes=${boxes.size} lines=${lines.size} " +
            "${w}x${h} precomputed=${precomputedBoxes != null} " +
            "getPx=${getPxMs}ms detPre=${detPreMs}ms detTensor=${detTensorMs}ms " +
            "detRun=${detRunMs}ms detRead=${detReadMs}ms detPost=${detPostMs}ms " +
            "sort=${sortMs}ms recPre=${recPreMs}ms recTensor=${recTensorMs}ms " +
            "recRun=${recRunMs}ms recDecode=${recDecodeMs}ms recRuns=$recRuns " +
            "post=${postMs}ms seg=${segMs}ms"
        val stages = JSONObject()
            .put("getPxMs", getPxMs)
            .put("detPreMs", detPreMs)
            .put("detTensorMs", detTensorMs)
            .put("detRunMs", detRunMs)
            .put("detReadMs", detReadMs)
            .put("detPostMs", detPostMs)
            .put("mergeMs", mergeMs)
            .put("sortMs", sortMs)
            .put("recPreMs", recPreMs)
            .put("recTensorMs", recTensorMs)
            .put("recRunMs", recRunMs)
            .put("recDecodeMs", recDecodeMs)
            .put("recRuns", recRuns)
            .put("postMs", postMs)
            .put("segMs", segMs)
            .put("detMs", detMs)
            .put("recMs", recMs)
            .put("totalMs", totalMs)
            .put("lineStages", lineStages)
        return Triple(OcrResult(
            lines = processed,
            blocks = blocks,
            engineName = name,
            elapsedMs = System.currentTimeMillis() - started,
            imageWidth = w,
            imageHeight = h,
            detBoxes = rawBoxes,
        ), perfLog, stages)
    }

    override fun detectBoxes(bitmap: Bitmap, config: OcrConfig): List<BoundingBox> =
        gate.enter { synchronized(lock) { detectBoxesLocked(bitmap, config) } }

    override fun detectLayout(bitmap: Bitmap, config: OcrConfig): DetectedLayout {
        val (layout, perfLog) = gate.enter {
            synchronized(lock) { detectLayoutLocked(bitmap, config) }
        }
        if (perfLog != null) AppLog.i("OcrPerf", perfLog)
        return layout
    }

    private fun detectBoxesLocked(bitmap: Bitmap, config: OcrConfig): List<BoundingBox> {
        ensureSessions()
        val w = bitmap.width
        val h = bitmap.height
        val pixels = IntArray(w * h)
        if (w > 0 && h > 0) bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
        return detectBoxesInternal(pixels, w, h, config)
    }

    private fun detectLayoutLocked(bitmap: Bitmap, config: OcrConfig): Pair<DetectedLayout, String?> {
        ensureSessions()
        val w = bitmap.width
        val h = bitmap.height
        if (!BuildConfig.DEBUG) {
            val pixels = IntArray(w * h)
            if (w > 0 && h > 0) bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
            val run = runDet(pixels, w, h, config)
            return Pair(
                DetPostprocess.processLayout(run.probMap, run.mapWidth, run.mapHeight, w, h),
                null,
            )
        }
        val started = SystemClock.elapsedRealtime()
        val getPxStart = SystemClock.elapsedRealtime()
        val pixels = IntArray(w * h)
        if (w > 0 && h > 0) bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
        val getPxMs = SystemClock.elapsedRealtime() - getPxStart
        val run = runDet(pixels, w, h, config)
        val postStart = SystemClock.elapsedRealtime()
        val layout = DetPostprocess.processLayout(run.probMap, run.mapWidth, run.mapHeight, w, h)
        val postMs = SystemClock.elapsedRealtime() - postStart
        val totalMs = SystemClock.elapsedRealtime() - started
        val perfLog = "detLayout getPx=${getPxMs}ms pre=${run.preMs}ms tensor=${run.tensorMs}ms " +
            "run=${run.runMs}ms read=${run.readMs}ms post=${postMs}ms total=${totalMs}ms " +
            "rawBoxes=${layout.boxes.size} components=${layout.components.size} " +
            "${w}x${h} detLongSide=${config.detLongSide}"
        return Pair(layout, perfLog)
    }

    private class DetRun(
        val probMap: FloatArray,
        val mapWidth: Int,
        val mapHeight: Int,
        val preMs: Long,
        val tensorMs: Long,
        val runMs: Long,
        val readMs: Long,
    )

    private fun runDet(pixels: IntArray, w: Int, h: Int, config: OcrConfig): DetRun {
        val debug = BuildConfig.DEBUG
        val preStart = if (debug) SystemClock.elapsedRealtime() else 0L
        val detInput = DetPreprocess.preprocess(pixels, w.coerceAtLeast(1), h.coerceAtLeast(1), config.detLongSide)
        val preMs = if (debug) SystemClock.elapsedRealtime() - preStart else 0L
        val e = env!!
        val tensorStart = if (debug) SystemClock.elapsedRealtime() else 0L
        val detTensor = createFloatTensor(
            e,
            detInput.data,
            longArrayOf(1, 3, detInput.height.toLong(), detInput.width.toLong()),
            0,
        )
        val tensorMs = if (debug) SystemClock.elapsedRealtime() - tensorStart else 0L
        val probMap: FloatArray
        var runMs = 0L
        var readMs = 0L
        var readStart = 0L
        try {
            val runStart = if (debug) SystemClock.elapsedRealtime() else 0L
            val detResult = detSession!!.run(mapOf("x" to detTensor))
            if (debug) runMs = SystemClock.elapsedRealtime() - runStart
            readStart = if (debug) SystemClock.elapsedRealtime() else 0L
            try {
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
                if (debug) readMs = SystemClock.elapsedRealtime() - readStart
            } catch (e: Throwable) {
                if (debug && readStart != 0L) readMs = SystemClock.elapsedRealtime() - readStart
                throw e
            }
        } finally {
            detTensor.close()
        }
        return DetRun(probMap, detInput.width, detInput.height, preMs, tensorMs, runMs, readMs)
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

        val cropPixels = IntArray(cw * ch)
        bitmap.getPixels(cropPixels, 0, cw, left, top, cw, ch)
        if (cropPixels.isEmpty()) return 0f

        // Rotate the crop by rotationDegrees (0/90/180/270 CW).
        val (rotatedPixels, rotatedW, rotatedH) = CropRotator.rotate(cropPixels, cw, ch, rotationDegrees)

        // Preprocess WITHOUT auto-rotate to avoid double-rotation hazard:
        // the probe path rotates the crop explicitly by rotationDegrees, so the
        // built-in tall-crop auto-rotate would over-rotate.
        val recInput = RecPreprocess.preprocessLine(rotatedPixels, rotatedW, rotatedH, autoRotate = false) ?: return 0f

        val e = env!!
        val recTensor = createFloatTensor(
            e,
            recInput.data,
            longArrayOf(1, 3, recInput.height.toLong(), recInput.width.toLong()),
            1,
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
                    return decoded.confidence.toFloat()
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
                detTensorBuffer = null
                recTensorBuffer = null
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