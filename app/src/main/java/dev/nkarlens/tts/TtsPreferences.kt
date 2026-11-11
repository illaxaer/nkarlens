package dev.nkarlens.tts

import android.content.SharedPreferences

/**
 * Persisted TTS settings: the chosen engine and voice.
 *
 * [engineId] stores a *voice's* engine identifier (a platform engine package or
 * label such as RHVoice), never a [TtsEngine.id] — the two are different
 * namespaces.
 */
interface TtsPreferences {
    var engineId: String?
    var voiceName: String?
}

/** [TtsPreferences] backed by Android's [SharedPreferences]. */
class SharedPreferencesTtsPreferences(private val prefs: SharedPreferences) : TtsPreferences {

    override var engineId: String?
        get() = prefs.getString(KEY_ENGINE_ID, null)
        set(value) {
            prefs.edit().putString(KEY_ENGINE_ID, value).apply()
        }

    override var voiceName: String?
        get() = prefs.getString(KEY_VOICE_NAME, null)
        set(value) {
            prefs.edit().putString(KEY_VOICE_NAME, value).apply()
        }

    private companion object {
        const val KEY_ENGINE_ID = "tts_engine_id"
        const val KEY_VOICE_NAME = "tts_voice_name"
    }
}
