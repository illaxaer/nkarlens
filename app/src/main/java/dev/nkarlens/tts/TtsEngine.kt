package dev.nkarlens.tts

/**
 * A text-to-speech implementation.
 *
 * [id] is *our* implementation identifier ("system" in v1.1) — distinct from
 * [TtsVoice.engineId], which identifies a platform engine such as RHVoice.
 */
interface TtsEngine {
    val id: String
    val displayName: String

    suspend fun initialize(): TtsInitResult

    /**
     * Drops the current platform engine (if any) and initializes a fresh one.
     *
     * Used by [TtsEngineRegistry.refresh] so a changed default engine or a
     * newly installed voice is picked up without restarting the process.
     */
    suspend fun reinitialize(): TtsInitResult = initialize()

    fun voices(): List<TtsVoice>

    suspend fun speak(request: TtsRequest): TtsResult

    fun stop()

    fun release()
}
