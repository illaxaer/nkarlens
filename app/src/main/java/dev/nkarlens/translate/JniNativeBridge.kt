package dev.nkarlens.translate

/**
 * JNI implementation of [NativeBridge]. The library is built by
 * `tools/native/build-nkarlens-translator.sh` and placed in `app/app/src/main/jniLibs/arm64-v8a/`.
 *
 * Loading is best-effort: a build without the native library still runs OCR and the
 * deterministic receipt parser, just without NMT.
 */
object JniNativeBridge : NativeBridge {

    @Volatile
    private var loaded = false

    @Volatile
    var loadError: String? = null
        private set

    @Synchronized
    fun createIfAvailable(): NativeBridge? {
        if (loaded) return this
        if (loadError != null) return null
        return try {
            System.loadLibrary("nkarlens_translator")
            loaded = true
            this
        } catch (t: Throwable) {
            loadError = t.message ?: t.javaClass.simpleName
            null
        }
    }

    override fun create(modelDir: String, nThreads: Int, appendSourceEos: Boolean): Long =
        nativeCreate(modelDir, nThreads, appendSourceEos)

    override fun translate(handle: Long, text: String, beamSize: Int): String =
        nativeTranslate(handle, text, beamSize)

    override fun translateBatch(handle: Long, lines: Array<String>, beamSize: Int): Array<String> =
        nativeTranslateBatch(handle, lines, beamSize)

    override fun close(handle: Long) = nativeClose(handle)

    private external fun nativeCreate(
        modelDir: String,
        nThreads: Int,
        appendSourceEos: Boolean,
    ): Long

    private external fun nativeTranslate(handle: Long, text: String, beamSize: Int): String

    private external fun nativeTranslateBatch(handle: Long, lines: Array<String>, beamSize: Int): Array<String>

    private external fun nativeClose(handle: Long)
}
