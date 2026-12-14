package dev.nkarlens.translate

import java.io.File

/**
 * [Translator] backed by a source-built CTranslate2/SentencePiece JNI library.
 *
 * One native handle is created lazily per language pair and reused for every block. Calls are
 * serialized because a CTranslate2 translator instance is not thread-safe for concurrent
 * `translate` calls.
 */
class NativeTranslator(
    private val bridge: NativeBridge,
    private val modelRoot: File,
    private val nThreads: Int = 4,
    private val appendSourceEos: Boolean = true,
) : Translator {

    override var name: String = "Marian / CTranslate2 JNI"
        private set

    override var supportsHybridBeam: Boolean = false
        private set

    private val lock = Any()
    private val handles = mutableMapOf<String, Long>()
    private val unhealthyTargets = mutableSetOf<String>()
    private var closed = false

    override fun isHealthy(target: String): Boolean = synchronized(lock) {
        target !in unhealthyTargets
    }

    override fun preload(source: String, target: String): Boolean = runCatching {
        synchronized(lock) {
            if (closed) throw IllegalStateException("Translator is closed")
            ensureHandleLocked(source, target)
            unhealthyTargets.remove(target)
            true
        }
    }.getOrElse {
        synchronized(lock) { unhealthyTargets.add(target) }
        false
    }

    override fun translate(text: String, source: String, target: String): String =
        translate(text, source, target, 0)

    override fun translate(text: String, source: String, target: String, beamSize: Int): String {
        synchronized(lock) {
            if (closed) throw IllegalStateException("Translator is closed")
            return try {
                val handle = ensureHandleLocked(source, target)
                translateChunked(handle, text, beamSize)
            } catch (error: Throwable) {
                unhealthyTargets.add(target)
                throw error
            }
        }
    }

    override fun translateLines(
        lines: List<String>,
        source: String,
        target: String,
    ): List<String> = translateLines(lines, source, target, 0)

    override fun translateLines(
        lines: List<String>,
        source: String,
        target: String,
        beamSize: Int,
    ): List<String> {
        if (lines.isEmpty()) return emptyList()
        synchronized(lock) {
            if (closed) throw IllegalStateException("Translator is closed")
            return try {
                val handle = ensureHandleLocked(source, target)
                if (lines.all { it.length <= TextChunker.MAX_CHARS }) {
                    val batch = bridge.translateBatch(handle, lines.toTypedArray(), beamSize)
                    if (batch.size == lines.size) return batch.toList()
                }
                lines.map { translateChunked(handle, it, beamSize) }
            } catch (error: Throwable) {
                unhealthyTargets.add(target)
                throw error
            }
        }
    }

    private fun translateChunked(handle: Long, text: String, beamSize: Int = 0): String {
        val chunks = TextChunker.chunk(text)
        if (chunks.isEmpty()) return ""
        return chunks.joinToString(" ") { translateChunk(handle, it, depth = 0, beamSize = beamSize) }
    }

    private fun translateChunk(handle: Long, text: String, depth: Int, beamSize: Int = 0): String {
        return try {
            bridge.translate(handle, text, beamSize)
        } catch (error: IllegalStateException) {
            if (depth >= MAX_SPLIT_DEPTH || text.length < 2 || !isLengthError(error)) {
                throw error
            }
            val parts = TextChunker.chunk(text, maxChars = maxOf(1, text.length / 2))
            if (parts.size <= 1) throw error
            parts.joinToString(" ") { translateChunk(handle, it, depth + 1, beamSize) }
        }
    }

    private fun isLengthError(error: Throwable): Boolean {
        val message = error.message.orEmpty().lowercase()
        return "position" in message || "too long" in message || "maximum" in message
    }

    override fun close() {
        synchronized(lock) {
            if (closed) return
            closed = true
            handles.values.forEach { handle -> runCatching { bridge.close(handle) } }
            handles.clear()
        }
    }

    private fun ensureHandleLocked(source: String, target: String): Long {
        if (closed) throw IllegalStateException("Translator is closed")
        val key = "$source-$target"
        handles[key]?.let { return it }

        val dir = ModelLocator.modelDir(modelRoot, source, target)
        check(ModelLocator.isModelComplete(dir)) {
            "Model pack is incomplete: ${dir.absolutePath}"
        }
        val handle = try {
            bridge.create(dir.absolutePath, nThreads, appendSourceEos)
        } catch (error: Throwable) {
            unhealthyTargets.add(target)
            throw error
        }
        if (handle == 0L) {
            unhealthyTargets.add(target)
            throw IllegalStateException("Native translator could not load ${dir.absolutePath}")
        }
        handles[key] = handle
        // A pack that ships nllb_tags.txt is an NLLB-200 model; flip the user-visible
        // name so the UI can show the right backend. Marian packs (the Tatoeba hy-en
        // model and the optional low-RAM fallback) never have that file.
        if (File(dir, "nllb_tags.txt").isFile) {
            name = "NLLB-200 / CTranslate2 JNI"
            supportsHybridBeam = true
        }
        return handle
    }

    private companion object {
        const val MAX_SPLIT_DEPTH = 4
    }
}
