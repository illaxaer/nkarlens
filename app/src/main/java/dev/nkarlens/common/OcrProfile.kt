package dev.nkarlens.common

import android.content.Context
import dev.nkarlens.BuildConfig
import dev.nkarlens.ocr.BoundingBox
import dev.nkarlens.ocr.OcrBlock
import dev.nkarlens.ocr.OcrResult
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * DEBUG-ONLY profiling knobs. Production defaults keep the shipping
 * configuration (intra-op up to 4, capped by available CPU cores after
 * 2026-12-26 device profiling; inter=1, photo det=2000, live Lens det=960).
 */
object OcrDebugConfig {
    @Volatile var intraOpThreads: Int =
        minOf(4, Runtime.getRuntime().availableProcessors().coerceAtLeast(1))
    @Volatile var interOpThreads: Int = 1
    @Volatile var detIntraOpThreads: Int? = null
    @Volatile var recIntraOpThreads: Int? = null
    @Volatile var detInterOpThreads: Int? = null
    @Volatile var recInterOpThreads: Int? = null
    @Volatile var cpuMemArena: Boolean? = null
    @Volatile var memoryPattern: Boolean? = null
    @Volatile var optimizationLevel: String? = null
    @Volatile var executionMode: String? = null
    @Volatile var executionProvider: String? = null
    @Volatile var nnapiFlags: String? = null
    @Volatile var ortVerbose: Boolean = false
    @Volatile var photoDetLongSide: Int = 2000
    @Volatile var captureDetLongSide: Int = 2000
    @Volatile var skipTranslate: Boolean = false
}

/** DEBUG-ONLY OCR/profile JSON dumps under filesDir/ocr-profile for offline analysis. */
object OcrProfileDump {
    private fun boxJson(b: BoundingBox): JSONArray =
        JSONArray().put(b.left).put(b.top).put(b.right).put(b.bottom)

    private fun write(context: Context, name: String, root: JSONObject) {
        if (!BuildConfig.DEBUG) return
        runCatching {
            val dir = File(context.filesDir, "ocr-profile").apply { mkdirs() }
            File(dir, name).writeText(root.toString(), Charsets.UTF_8)
        }
    }

    fun engine(context: Context, result: OcrResult, stages: JSONObject, detLongSide: Int, precomputedCount: Int?) {
        if (!BuildConfig.DEBUG) return
        val root = JSONObject()
            .put("ts", System.currentTimeMillis())
            .put("engine", result.engineName)
            .put("elapsedMs", result.elapsedMs)
            .put("width", result.imageWidth)
            .put("height", result.imageHeight)
            .put("detLongSide", detLongSide)
            .put("precomputedBoxes", precomputedCount ?: -1)
            .put("stages", stages)
        val lines = JSONArray()
        result.lines.forEach { line ->
            lines.put(
                JSONObject()
                    .put("text", line.text)
                    .put("confidence", line.confidence)
                    .put("bbox", boxJson(line.bbox)),
            )
        }
        root.put("lines", lines)
        root.put("detBoxes", JSONArray().also { arr -> result.detBoxes.forEach { arr.put(boxJson(it)) } })
        val blocks = JSONArray()
        result.blocks.forEach { block ->
            blocks.put(blockJson(block))
        }
        root.put("blocks", blocks)
        write(context, "last-engine.json", root)
    }

    private fun blockJson(block: OcrBlock): JSONObject {
        val lines = JSONArray()
        block.lines.forEach { lines.put(it.text) }
        return JSONObject()
            .put("text", block.text)
            .put("confidence", block.confidence)
            .put("bbox", boxJson(block.bbox))
            .put("type", block.type.name)
            .put("lines", lines)
    }

    fun event(context: Context, name: String, data: JSONObject) {
        if (!BuildConfig.DEBUG) return
        write(context, name, data)
    }
}
