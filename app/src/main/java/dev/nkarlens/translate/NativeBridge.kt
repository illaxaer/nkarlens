package dev.nkarlens.translate

/**
 * Thin JNI boundary. Kept separate from [NativeTranslator] so the Kotlin logic is testable on
 * the JVM without loading a native library.
 */
interface NativeBridge {

    /** Returns a non-zero handle, or 0 when the model directory could not be loaded. */
    fun create(modelDir: String, nThreads: Int, appendSourceEos: Boolean): Long

    fun translate(handle: Long, text: String, beamSize: Int): String

    fun translateBatch(handle: Long, lines: Array<String>, beamSize: Int): Array<String>

    // Convenience overloads preserving the old two-argument call sites.
    fun translate(handle: Long, text: String): String = translate(handle, text, 0)

    fun translateBatch(handle: Long, lines: Array<String>): Array<String> =
        translateBatch(handle, lines, 0)

    fun close(handle: Long)
}
