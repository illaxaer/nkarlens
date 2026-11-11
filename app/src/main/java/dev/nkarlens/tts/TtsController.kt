package dev.nkarlens.tts

import kotlinx.coroutines.CancellationException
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

    /**
     * Engine currently speaking, so [stop] reaches it even if the registry
     * selection changed while speech was in flight.
     */
    private var activeEngine: TtsEngine? = null

    /**
     * Identifies the in-flight [speak]. A result is published only while its
     * generation is still current, so [stop], [refresh] or a voice change can
     * never be overwritten by a late result.
     */
    private var speakGeneration = 0

    /**
     * Re-initializes the engines and publishes the resulting state.
     *
     * Speech is stopped first: re-initializing the engine while audio keeps
     * playing would publish `Initializing`/`Ready` and disable Stop, leaving
     * the user unable to silence it.
     */
    suspend fun refresh() {
        if (_state.value is TtsState.Speaking) stop()
        _state.value = TtsState.Initializing
        _state.value = registry.refresh()
    }

    /**
     * Speaks [text] with the selected voice, updating [state] around the call:
     * [TtsState.Speaking] while the engine works, then [TtsState.Ready],
     * [TtsState.Error] or [TtsState.MissingVoice] from the [TtsResult].
     *
     * A failed refresh can leave [TtsEngineRegistry.selectedVoice] stale, so the
     * engine is only reached from [TtsState.Ready] — anything else (after the
     * brief's one retry from `MissingVoice`, or from `Error`) is `Unavailable`.
     */
    suspend fun speak(text: String): TtsResult {
        if (_state.value is TtsState.MissingVoice || _state.value is TtsState.Error) {
            refresh()
        }
        if (_state.value !is TtsState.Ready) return TtsResult.Unavailable
        val voice = registry.selectedVoice() ?: return TtsResult.Unavailable
        val engine = registry.engineFor(voice) ?: run {
            val message = "No engine for voice ${voice.name}"
            _state.value = TtsState.Error(message)
            return TtsResult.Error(message)
        }
        activeEngine = engine
        val generation = ++speakGeneration
        _state.value = TtsState.Speaking
        val result = try {
            engine.speak(TtsRequest(text, voice))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            TtsResult.Error(failure.message ?: failure.javaClass.simpleName)
        } finally {
            if (generation == speakGeneration) activeEngine = null
        }
        if (generation == speakGeneration) {
            _state.value = when (result) {
                TtsResult.Spoken -> TtsState.Ready(voice.engineId, voice.name)
                is TtsResult.Error -> TtsState.Error(result.message)
                TtsResult.Unavailable -> TtsState.MissingVoice("Voice ${voice.name} unavailable")
            }
        }
        return result
    }

    /**
     * Stops speech and restores [TtsState.Ready] when a voice exists.
     *
     * Only a [TtsState.Ready] or [TtsState.Speaking] state may drive the engine:
     * after a failed refresh the registry selection is stale, so `stop()` must
     * neither reach the engine nor publish `Ready` over the failure state.
     * [activeEngine] wins over the registry lookup so a voice change during
     * speech cannot leave the real speaker running.
     */
    fun stop() {
        if (_state.value !is TtsState.Ready && _state.value !is TtsState.Speaking) return
        speakGeneration++
        val voice = registry.selectedVoice()
        val engine = activeEngine ?: voice?.let { registry.engineFor(it) }
        activeEngine = null
        if (engine == null || voice == null) return
        engine.stop()
        _state.value = TtsState.Ready(voice.engineId, voice.name)
    }

    /**
     * Persists [voice] as the selection and publishes [TtsState.Ready] for it.
     *
     * Speech is stopped first so the old engine cannot keep talking while the
     * UI shows the new voice with Stop disabled.
     */
    fun selectVoice(voice: TtsVoice) {
        if (_state.value is TtsState.Speaking) stop()
        registry.selectVoice(voice)
        val engine = registry.engineFor(voice)
        _state.value = if (engine != null) {
            TtsState.Ready(voice.engineId, voice.name)
        } else {
            TtsState.Error("No engine for voice ${voice.name}")
        }
    }

    fun availableVoices(): List<TtsVoice> = registry.availableVoices()

    fun release() = registry.release()
}
