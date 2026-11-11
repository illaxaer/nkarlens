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

    override val name: String = "OPUS-MT / CTranslate2 JNI"

    private val lock = Any()
    private val handles = mutableMapOf<String, Long>()

    override fun preload(source: String, target: String): Boolean = runCatching {
        ensureHandle(source, target)
        true
    }.getOrDefault(false)

    override fun translate(text: String, source: String, target: String): String {
        val handle = ensureHandle(source, target)
        synchronized(lock) {
            return bridge.translate(handle, text)
        }
    }

    override fun translateLines(
        lines: List<String>,
        source: String,
        target: String,
    ): List<String> {
        if (lines.isEmpty()) return emptyList()
        val handle = ensureHandle(source, target)
        synchronized(lock) {
            val batch = bridge.translateBatch(handle, lines.toTypedArray())
            if (batch.size == lines.size) return batch.toList()
            return lines.map { bridge.translate(handle, it) }
        }
    }

    override fun close() {
        synchronized(lock) {
            handles.values.forEach { handle -> runCatching { bridge.close(handle) } }
            handles.clear()
        }
    }

    private fun ensureHandle(source: String, target: String): Long {
        val key = "$source-$target"
        synchronized(lock) {
            handles[key]?.let { return it }

            val dir = ModelLocator.modelDir(modelRoot, source, target)
            check(ModelLocator.isModelComplete(dir)) {
                "Model pack is incomplete: ${dir.absolutePath}"
            }
            val handle = bridge.create(dir.absolutePath, nThreads, appendSourceEos)
            check(handle != 0L) {
                "Native translator could not load ${dir.absolutePath}"
            }
            handles[key] = handle
            return handle
        }
    }
}
