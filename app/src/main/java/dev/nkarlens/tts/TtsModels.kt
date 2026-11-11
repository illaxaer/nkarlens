package dev.nkarlens.tts

import java.util.Locale
import java.util.UUID

/**
 * A voice offered by a TTS engine.
 *
 * [engineId] is the *engine's* Android identifier (package name or label, e.g.
 * "com.github.olga_yakovleva.rhvoice.android"), not the [TtsEngine.id] of our
 * own implementation.
 */
data class TtsVoice(
    val engineId: String,
    val name: String,
    val locale: Locale,
    val quality: Int = 0,
    val requiresNetwork: Boolean = false,
) {
    /** True for Armenian voices (Eastern `hy` and Western `hyw`). */
    val isArmenian: Boolean
        get() = locale.language.startsWith("hy")
}

data class TtsRequest(
    val text: String,
    val voice: TtsVoice? = null,
    val rate: Float = 1.0f,
    val pitch: Float = 1.0f,
    val utteranceId: String = UUID.randomUUID().toString(),
)

sealed interface TtsResult {
    data object Spoken : TtsResult
    data object Unavailable : TtsResult
    data class Error(val message: String) : TtsResult
}

sealed interface TtsInitResult {
    data object Ready : TtsInitResult
    data class Unavailable(val reason: String) : TtsInitResult
    data class Error(val message: String) : TtsInitResult
}

sealed interface TtsState {
    data object Initializing : TtsState
    data class Ready(val engineName: String, val voiceName: String) : TtsState
    data object Speaking : TtsState
    data class MissingVoice(val message: String) : TtsState
    data class Error(val message: String) : TtsState
}
