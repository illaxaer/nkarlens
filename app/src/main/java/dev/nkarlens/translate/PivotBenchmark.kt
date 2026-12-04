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
            AppLog.w("PIVOT", "native bridge unavailable")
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
                        "PIVOT",
                        "direct hy-ru=${direct.ms}ms pivot hy-en=${toEn.ms}ms " +
                            "en-ru=${toRu.ms}ms total=${toEn.ms + toRu.ms}ms " +
                            "en='${toEn.value.take(80)}' ru='${toRu.value.take(80)}'",
                    )
                }
            }
        }
    }

    private data class Timed<T>(val value: T, val ms: Long)

    private inline fun <T> measure(block: () -> T): Timed<T> {
        val started = System.currentTimeMillis()
        val value = block()
        return Timed(value, System.currentTimeMillis() - started)
    }
}
