package dev.nkarlens.translate

import dev.nkarlens.common.AppLog
import java.io.File

/**
 * DEBUG-ONLY benchmark for the en-ru pivot experiment.
 *
 * The normal app source is Armenian. This helper is reachable only from a
 * debug build via the MainActivity intent extra; remove it before release.
 */
object PivotBenchmark {

    fun run(root: File, text: String) {
        val bridge = JniNativeBridge.createIfAvailable() ?: run {
            AppLog.w(TAG, "native bridge unavailable")
            return
        }
        NativeTranslator(bridge, root).use { hyRu ->
            NativeTranslator(bridge, root).use { hyEn ->
                NativeTranslator(bridge, root).use { enRu ->
                    val direct = measure {
                        hyRu.translate(text, "hy", "ru")
                    }
                    val toEn = measure {
                        hyEn.translate(text, "hy", "en")
                    }
                    val toRu = measure {
                        enRu.translate(toEn.value, "en", "ru")
                    }
                    AppLog.i(
                        TAG,
                        "direct hy-ru=${direct.ms}ms pivot hy-en=${toEn.ms}ms " +
                            "en-ru=${toRu.ms}ms total=${toEn.ms + toRu.ms}ms " +
                            "en='${toEn.value.take(80)}' ru='${toRu.value.take(80)}'",
                    )
                }
            }
        }
    }

    /**
     * DEBUG-ONLY file benchmark. Input: one non-empty Armenian line per row.
     * Output: TSV with batch and per-line translations plus timings.
     *
     * Direct and pivot phases use separate translator instances so all three
     * model packs are never resident at once on a phone.
     */
    fun runFile(root: File, input: File, output: File, limit: Int = 64) {
        val lines = runCatching {
            input.readLines(Charsets.UTF_8)
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .take(limit.coerceIn(1, 200))
        }.getOrElse { error ->
            AppLog.w(TAG, "file read failed: ${input.absolutePath}: ${error.message}")
            return
        }
        if (lines.isEmpty()) {
            AppLog.w(TAG, "file is empty: ${input.absolutePath}")
            return
        }
        val bridge = JniNativeBridge.createIfAvailable() ?: run {
            AppLog.w(TAG, "native bridge unavailable")
            return
        }

        val direct = runCatching {
            NativeTranslator(bridge, root).use { translator ->
                val loadStarted = System.currentTimeMillis()
                val ready = translator.preload("hy", "ru")
                AppLog.i(
                    TAG,
                    "file direct preload=${System.currentTimeMillis() - loadStarted}ms " +
                        "ready=$ready lines=${lines.size}",
                )
                if (!ready) return@use null
                warmUp { translator.translate("Բրաուզերի պաշտպանություն", "hy", "ru") }
                val batch = measure { translator.translateLines(lines, "hy", "ru") }
                val perLine = lines.take(PER_LINE_LIMIT).map { line ->
                    measure { translator.translate(line, "hy", "ru") }.ms
                }
                AppLog.i(
                    TAG,
                    "file direct batch=${batch.ms}ms per-line=${perLine}ms",
                )
                DirectResult(batch.value, perLine)
            }
        }.getOrElse { error ->
            AppLog.w(TAG, "direct phase failed: ${error.message}")
            null
        } ?: return

        val pivot = runCatching {
            NativeTranslator(bridge, root).use { translator ->
                val loadStarted = System.currentTimeMillis()
                val hyEnReady = translator.preload("hy", "en")
                val enRuReady = translator.preload("en", "ru")
                AppLog.i(
                    TAG,
                    "file pivot preload=${System.currentTimeMillis() - loadStarted}ms " +
                        "hy-en=$hyEnReady en-ru=$enRuReady lines=${lines.size}",
                )
                if (!hyEnReady || !enRuReady) return@use null
                warmUp {
                    val warmEn = translator.translate("Բրաուզերի պաշտպանություն", "hy", "en")
                    translator.translate(warmEn, "en", "ru")
                }
                val toEn = measure { translator.translateLines(lines, "hy", "en") }
                val toRu = measure { translator.translateLines(toEn.value, "en", "ru") }
                val perLine = lines.take(PER_LINE_LIMIT).map { line ->
                    val en = measure { translator.translate(line, "hy", "en") }
                    val ru = measure { translator.translate(en.value, "en", "ru") }
                    en.ms to ru.ms
                }
                AppLog.i(
                    TAG,
                    "file pivot batch hy-en=${toEn.ms}ms en-ru=${toRu.ms}ms " +
                        "total=${toEn.ms + toRu.ms}ms per-line=${perLine.map { it.first + it.second }}ms",
                )
                PivotResult(toEn.value, toRu.value, perLine)
            }
        }.getOrElse { error ->
            AppLog.w(TAG, "pivot phase failed: ${error.message}")
            null
        } ?: return

        output.parentFile?.mkdirs()
        output.bufferedWriter(Charsets.UTF_8).use { writer ->
            writer.write(
                "index\tsource\tdirect_ru\tpivot_en\tpivot_ru\t" +
                    "direct_line_ms\thy_en_line_ms\ten_ru_line_ms\n",
            )
            lines.forEachIndexed { index, line ->
                val directText = direct.lines.getOrNull(index).orEmpty()
                val enText = pivot.enLines.getOrNull(index).orEmpty()
                val ruText = pivot.ruLines.getOrNull(index).orEmpty()
                val directMs = direct.perLineMs.getOrNull(index)
                val enMs = pivot.perLineMs.getOrNull(index)?.first
                val ruMs = pivot.perLineMs.getOrNull(index)?.second
                writer.write(
                    listOf(
                        index.toString(),
                        line,
                        directText,
                        enText,
                        ruText,
                        directMs?.toString().orEmpty(),
                        enMs?.toString().orEmpty(),
                        ruMs?.toString().orEmpty(),
                    ).joinToString("\t") { it.replace('\t', ' ').replace('\n', ' ') },
                )
                writer.write("\n")
            }
        }
        AppLog.i(TAG, "file output=${output.absolutePath} lines=${lines.size}")
    }

    private data class Timed<T>(val value: T, val ms: Long)

    private data class DirectResult(val lines: List<String>, val perLineMs: List<Long>)

    private data class PivotResult(
        val enLines: List<String>,
        val ruLines: List<String>,
        val perLineMs: List<Pair<Long, Long>>,
    )

    private inline fun warmUp(block: () -> Unit) {
        runCatching(block)
    }

    private inline fun <T> measure(block: () -> T): Timed<T> {
        val started = System.currentTimeMillis()
        val value = block()
        return Timed(value, System.currentTimeMillis() - started)
    }

    private const val TAG = "PIVOT"
    private const val PER_LINE_LIMIT = 10
}
