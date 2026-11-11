package dev.nkarlens.tts

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Drives a [TtsEngineRegistry] and exposes the current [TtsState] to the UI.
 *
 * The state flow starts at [TtsState.Initializing] and only moves to
 * [TtsState.Ready] once a refresh (or an explicit [selectVoice]) found an
 * Armenian voice, so consumers can rely on [state] instead of probing the
 * registry — whose [TtsEngineRegistry.selectedVoice] can be stale after a
 * failed refresh.
 */
class TtsController(private val registry: TtsEngineRegistry) {

    private val _state = MutableStateFlow<TtsState>(TtsState.Initializing)

    val state: StateFlow<TtsState> = _state.asStateFlow()

    /** Re-initializes the engines and publishes the resulting state. */
    suspend fun refresh() {
        _state.value = registry.refresh()
    }

    /**
     * Speaks [text] with the selected voice, updating [state] around the call:
     * [TtsState.Speaking] while the engine works, then [TtsState.Ready],
     * [TtsState.Error] or [TtsState.MissingVoice] from the [TtsResult].
     */
    suspend fun speak(text: String): TtsResult {
        if (_state.value is TtsState.MissingVoice) {
            refresh()
            if (_state.value is TtsState.MissingVoice) return TtsResult.Unavailable
        }
        val voice = registry.selectedVoice() ?: return TtsResult.Unavailable
        val engine = registry.engineFor(voice) ?: run {
            val message = "No engine for voice ${voice.name}"
            _state.value = TtsState.Error(message)
            return TtsResult.Error(message)
        }
        _state.value = TtsState.Speaking
        val result = engine.speak(TtsRequest(text, voice))
        _state.value = when (result) {
            TtsResult.Spoken -> TtsState.Ready(engine.displayName, voice.name)
            is TtsResult.Error -> TtsState.Error(result.message)
            TtsResult.Unavailable -> TtsState.MissingVoice("Voice ${voice.name} unavailable")
        }
        return result
    }

    /** Stops the selected engine and restores [TtsState.Ready] when a voice exists. */
    fun stop() {
        val voice = registry.selectedVoice() ?: return
        val engine = registry.engineFor(voice) ?: return
        engine.stop()
        _state.value = TtsState.Ready(engine.displayName, voice.name)
    }

    /** Persists [voice] as the selection and publishes [TtsState.Ready] for it. */
    fun selectVoice(voice: TtsVoice) {
        registry.selectVoice(voice)
        val engine = registry.engineFor(voice)
        _state.value = if (engine != null) {
            TtsState.Ready(engine.displayName, voice.name)
        } else {
            TtsState.Error("No engine for voice ${voice.name}")
        }
    }

    fun availableVoices(): List<TtsVoice> = registry.availableVoices()

    fun release() = registry.release()
}
