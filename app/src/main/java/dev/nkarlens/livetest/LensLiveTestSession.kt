package dev.nkarlens.livetest

/**
 * Records one autonomous live-mode test run.
 *
 * The session is shared by the injected-frame runner and the debug menu entry,
 * and is written by both the main thread and OCR callbacks; every accessor is
 * synchronized. Timings are offsets from [startMs], clamped at zero.
 */
class LensLiveTestSession(
    private val mode: String,
    private val photo: String?,
    private val device: String,
    private val app: String,
    private val startMs: Long = System.currentTimeMillis(),
    private val nowMs: () -> Long = System::currentTimeMillis,
) {
    private data class Event(
        val tMs: Long,
        val name: String,
        val detail: String?,
    )

    private val metrics = linkedMapOf<String, Any?>(
        "cameraBindMs" to null,
        "firstFrameMs" to null,
        "firstOcrMs" to null,
        "firstDetectionMs" to null,
        "firstArmenianMs" to null,
        "firstTextMs" to null,
        "blocks" to null,
        "detMs" to null,
        "recMs" to null,
        "detLongSide" to null,
        "warmupSharpness" to null,
        "sharpSharpness" to null,
        "lines" to null,
    )

    private val events = mutableListOf<Event>()

    @Synchronized
    fun elapsedMs(): Long = (nowMs() - startMs).coerceAtLeast(0L)

    @Synchronized
    fun lensEntered() {
        event("lens_entered")
    }

    @Synchronized
    fun cameraBound() {
        setFirst("cameraBindMs")
        event("camera_bound")
    }

    @Synchronized
    fun frame(index: Int, sharpness: Double) {
        when (index) {
            0 -> metrics["warmupSharpness"] = sharpness
            1 -> metrics["sharpSharpness"] = sharpness
        }
        setFirst("firstFrameMs")
        event("frame", "index=$index sharpness=$sharpness")
    }

    @Synchronized
    fun blurrySkipped(sharpness: Double) {
        event("blurry_skipped", "sharpness=$sharpness")
    }

    @Synchronized
    fun ocrStarted() {
        setFirst("firstOcrMs")
        event("ocr_started")
    }

    @Synchronized
    fun detected(boxes: Int, detMs: Long) {
        setFirst("firstDetectionMs")
        metrics["detMs"] = detMs
        event("detected", "boxes=$boxes detMs=$detMs")
    }

    @Synchronized
    fun lineRecognized(text: String, armenian: Boolean) {
        if (armenian) {
            setFirst("firstArmenianMs")
        }
        event("line_recognized", "armenian=$armenian text=$text")
    }

    @Synchronized
    fun ocrDone(blocks: Int, lines: List<String>) {
        metrics["blocks"] = blocks
        metrics["lines"] = lines.toList()
        val detectionMs = metrics["firstDetectionMs"] as? Long
        metrics["recMs"] = if (detectionMs == null) {
            null
        } else {
            (elapsedMs() - detectionMs).coerceAtLeast(0L)
        }
        event("ocr_done", "blocks=$blocks")
    }

    @Synchronized
    fun firstText() {
        val alreadySeen = metrics["firstTextMs"] != null
        setFirst("firstTextMs")
        if (!alreadySeen) event("first_text")
    }

    @Synchronized
    fun timeout() {
        event("timeout")
    }

    @Synchronized
    fun aborted(reason: String) {
        event("aborted", reason)
    }

    @Synchronized
    fun setDetLongSide(value: Int) {
        metrics["detLongSide"] = value
        event("det_long_side", "value=$value")
    }

    @Synchronized
    fun event(name: String, detail: String? = null) {
        events += Event(elapsedMs(), name, detail)
    }

    @Synchronized
    fun toJson(result: String): String = buildString {
        append('{')
        appendField("result", result)
        append(',')
        appendField("mode", mode)
        append(',')
        appendField("photo", photo)
        append(',')
        appendField("device", device)
        append(',')
        appendField("app", app)
        append(',')
        appendField("startMs", startMs)
        append(',')
        appendField("elapsedMs", elapsedMs())
        metrics.forEach { (key, value) ->
            append(',')
            appendField(key, value)
        }
        append(",\"events\":[")
        events.forEachIndexed { index, event ->
            if (index > 0) append(',')
            append('{')
            appendField("tMs", event.tMs)
            append(',')
            appendField("name", event.name)
            if (event.detail != null) {
                append(',')
                appendField("detail", event.detail)
            }
            append('}')
        }
        append("]}")
    }

    private fun setFirst(key: String) {
        if (metrics[key] == null) {
            metrics[key] = elapsedMs()
        }
    }

    private fun StringBuilder.appendField(name: String, value: Any?) {
        appendJsonString(name)
        append(':')
        when (value) {
            null -> append("null")
            is String -> appendJsonString(value)
            is Iterable<*> -> {
                append('[')
                value.forEachIndexed { index, item ->
                    if (index > 0) append(',')
                    if (item == null) append("null") else appendJsonString(item.toString())
                }
                append(']')
            }
            else -> append(value.toString())
        }
    }

    private fun StringBuilder.appendJsonString(value: String) {
        append('"')
        for (ch in value) {
            when (ch) {
                '"' -> append("\\\"")
                '\\' -> append("\\\\")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else ->
                    if (ch < ' ') {
                        append("\\u")
                        append(ch.code.toString(16).padStart(4, '0'))
                    } else {
                        append(ch)
                    }
            }
        }
        append('"')
    }
}
