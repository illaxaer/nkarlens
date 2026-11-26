package dev.nkarlens.translate

import java.io.Closeable

/** Translation boundary used by the UI and by tests. Implementations are local-only. */
interface Translator : Closeable {
    val name: String

    /** Loads the model pair if needed. Returns false when the pair is unavailable. */
    fun preload(source: String, target: String): Boolean

    fun translate(text: String, source: String, target: String): String

    // Beam size override (0 = implementation default). Default delegates to the
    // no-override variant so existing implementations and fakes keep working.
    fun translate(text: String, source: String, target: String, beamSize: Int): String =
        translate(text, source, target)

    fun translateLines(lines: List<String>, source: String, target: String): List<String>

    fun translateLines(lines: List<String>, source: String, target: String, beamSize: Int): List<String> =
        translateLines(lines, source, target)

    /** Returns false when the translator has recorded a failure for [target]. */
    fun isHealthy(target: String): Boolean = true

    /** True when this implementation supports the hybrid beam heuristics (NLLB packs). */
    val supportsHybridBeam: Boolean get() = false
}
