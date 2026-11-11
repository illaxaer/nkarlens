package dev.nkarlens.tts

/**
 * Tracks the available TTS engines and the currently selected voice.
 *
 * The selection is persisted through [preferences] so that a [refresh] restores
 * the user's explicit choice while it still exists, falling back to the best
 * Armenian voice otherwise.
 */
class TtsEngineRegistry(
    private val engines: List<TtsEngine>,
    private val preferences: TtsPreferences,
) {
    /** Voices of the engines that initialized successfully at the last [refresh]. */
    private var readyEngines: List<Pair<TtsEngine, List<TtsVoice>>> = emptyList()

    private var selected: TtsVoice? = null

    /**
     * Re-initializes every engine (so a changed default engine or new voice is
     * picked up) and selects the best available Armenian voice, persisting the
     * result.
     */
    suspend fun refresh(): TtsState {
        val ready = mutableListOf<Pair<TtsEngine, List<TtsVoice>>>()
        var firstReason: String? = null
        for (engine in engines) {
            when (val result = engine.reinitialize()) {
                TtsInitResult.Ready -> ready += engine to engine.voices()
                is TtsInitResult.Unavailable ->
                    if (firstReason == null) firstReason = result.reason
                is TtsInitResult.Error ->
                    if (firstReason == null) firstReason = result.message
            }
        }
        readyEngines = ready
        if (ready.isEmpty()) {
            return TtsState.Error(firstReason ?: "No TTS engine available")
        }

        val voice = ArmenianVoiceSelector.select(
            ready.flatMap { it.second },
            preferences.engineId,
            preferences.voiceName,
        ) ?: return TtsState.MissingVoice("No Armenian voice available")

        selectVoice(voice)
        return TtsState.Ready(voice.engineId, voice.name)
    }

    /**
     * Armenian voices collected from the engines that initialized at the last
     * [refresh].
     *
     * Non-Armenian voices are deliberately hidden: letting the UI select one
     * would bypass [ArmenianVoiceSelector] and reach the engine with a voice
     * the layer cannot guarantee.
     */
    fun availableVoices(): List<TtsVoice> =
        readyEngines.flatMap { it.second }.filter { it.isArmenian }

    fun selectedVoice(): TtsVoice? = selected

    /** Persists [voice] as the current selection. */
    fun selectVoice(voice: TtsVoice) {
        selected = voice
        preferences.engineId = voice.engineId
        preferences.voiceName = voice.name
    }

    /**
     * The engine exposing [voice], matched by [TtsVoice.engineId] + name.
     *
     * Deliberately not compared against [TtsEngine.id]: [TtsVoice.engineId] is
     * the platform engine package/label (e.g. RHVoice), while [TtsEngine.id] is
     * our implementation id ("system" in v1.1).
     */
    fun engineFor(voice: TtsVoice): TtsEngine? =
        engines.firstOrNull { engine -> engine.voices().any { it.matches(voice) } }

    fun release() {
        engines.forEach { it.release() }
    }

    private fun TtsVoice.matches(other: TtsVoice): Boolean =
        engineId == other.engineId && name == other.name
}
