package dev.nkarlens.spell

import android.content.SharedPreferences

/**
 * User-facing switches for [SafeNormalizer].
 *
 * The master switch is the rollback mechanism: turning it off disables every
 * correction category without uninstalling the app. Category switches stay
 * stored while the master is off, so turning it back on restores the user's
 * previous selection.
 */
class NormalizerPreferences(private val prefs: SharedPreferences) {

    var enabled: Boolean
        get() = prefs.getBoolean(KEY_ENABLED, true)
        set(value) = prefs.edit().putBoolean(KEY_ENABLED, value).apply()

    var edge: Boolean
        get() = prefs.getBoolean(KEY_EDGE, true)
        set(value) = prefs.edit().putBoolean(KEY_EDGE, value).apply()

    var homoglyph: Boolean
        get() = prefs.getBoolean(KEY_HOMOGLYPH, true)
        set(value) = prefs.edit().putBoolean(KEY_HOMOGLYPH, value).apply()

    var service: Boolean
        get() = prefs.getBoolean(KEY_SERVICE, true)
        set(value) = prefs.edit().putBoolean(KEY_SERVICE, value).apply()

    var showCorrectedOriginal: Boolean
        get() = prefs.getBoolean(KEY_SHOW_CORRECTED, false)
        set(value) = prefs.edit().putBoolean(KEY_SHOW_CORRECTED, value).apply()

    /** Categories to enable, or an empty set when the master switch is off. */
    fun enabledCategories(): Set<Category> {
        if (!enabled) return emptySet()
        return buildSet {
            if (edge) add(Category.EDGE)
            if (homoglyph) add(Category.HOMOGLYPH)
            if (service) add(Category.SERVICE)
        }
    }

    /**
     * Restores the normalizer defaults without touching unrelated keys in the
     * shared `settings` file (hybrid beam settings live there too).
     */
    fun reset() {
        prefs.edit()
            .remove(KEY_ENABLED)
            .remove(KEY_EDGE)
            .remove(KEY_HOMOGLYPH)
            .remove(KEY_SERVICE)
            .remove(KEY_SHOW_CORRECTED)
            .apply()
    }

    companion object {
        const val FILE = "settings"

        private const val KEY_ENABLED = "normalizer_enabled"
        private const val KEY_EDGE = "normalizer_edge"
        private const val KEY_HOMOGLYPH = "normalizer_homoglyph"
        private const val KEY_SERVICE = "normalizer_service"
        private const val KEY_SHOW_CORRECTED = "normalizer_show_corrected"
    }
}
