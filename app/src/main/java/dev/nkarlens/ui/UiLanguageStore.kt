package dev.nkarlens.ui

import android.content.SharedPreferences

/** Persists the interface language in the shared [FILE] preferences. */
class UiLanguageStore(private val prefs: SharedPreferences) {

    fun load(): UiLanguage = UiLanguage.fromTag(prefs.getString(KEY, null))

    fun save(language: UiLanguage) {
        prefs.edit().putString(KEY, language.tag).apply()
    }

    companion object {
        const val FILE = "settings"
        const val KEY = "ui_language"
    }
}
