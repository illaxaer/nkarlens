package dev.nkarlens.spell

import android.content.SharedPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NormalizerPreferencesTest {

    @Test
    fun defaultsAreSafe() {
        val prefs = NormalizerPreferences(FakeSharedPreferences())

        assertTrue(prefs.enabled)
        assertTrue(prefs.edge)
        assertTrue(prefs.homoglyph)
        assertTrue(prefs.service)
        assertFalse(prefs.showCorrectedOriginal)
        assertEquals(
            setOf(Category.EDGE, Category.HOMOGLYPH, Category.SERVICE),
            prefs.enabledCategories(),
        )
    }

    @Test
    fun togglesRoundTrip() {
        val prefs = NormalizerPreferences(FakeSharedPreferences())

        prefs.enabled = false
        prefs.edge = false
        prefs.homoglyph = false
        prefs.service = false
        prefs.showCorrectedOriginal = true

        assertFalse(prefs.enabled)
        assertFalse(prefs.edge)
        assertFalse(prefs.homoglyph)
        assertFalse(prefs.service)
        assertTrue(prefs.showCorrectedOriginal)
        assertTrue(prefs.enabledCategories().isEmpty())
    }

    @Test
    fun masterSwitchGatesCategories() {
        val prefs = NormalizerPreferences(FakeSharedPreferences())

        prefs.enabled = false

        assertTrue(prefs.edge)
        assertTrue(prefs.homoglyph)
        assertTrue(prefs.service)
        assertTrue(prefs.enabledCategories().isEmpty())
    }

    @Test
    fun resetRestoresDefaultsAndKeepsOtherSettings() {
        val raw = FakeSharedPreferences()
        raw.edit().putInt("hybrid_min_words", 7).apply()
        val prefs = NormalizerPreferences(raw)
        prefs.enabled = false
        prefs.edge = false
        prefs.showCorrectedOriginal = true

        prefs.reset()

        assertTrue(prefs.enabled)
        assertTrue(prefs.edge)
        assertTrue(prefs.homoglyph)
        assertTrue(prefs.service)
        assertFalse(prefs.showCorrectedOriginal)
        assertEquals(7, raw.getInt("hybrid_min_words", 0))
    }

    private class FakeSharedPreferences : SharedPreferences {
        private val values = mutableMapOf<String, Any?>()

        override fun getAll(): MutableMap<String, *> = values.toMutableMap()

        override fun getString(key: String, defValue: String?): String? =
            values[key] as? String ?: defValue

        @Suppress("UNCHECKED_CAST")
        override fun getStringSet(key: String, defValues: MutableSet<String>?): MutableSet<String>? =
            values[key] as? MutableSet<String> ?: defValues

        override fun getInt(key: String, defValue: Int): Int = values[key] as? Int ?: defValue

        override fun getLong(key: String, defValue: Long): Long = values[key] as? Long ?: defValue

        override fun getFloat(key: String, defValue: Float): Float = values[key] as? Float ?: defValue

        override fun getBoolean(key: String, defValue: Boolean): Boolean =
            values[key] as? Boolean ?: defValue

        override fun contains(key: String): Boolean = values.containsKey(key)

        override fun edit(): SharedPreferences.Editor = Editor()

        override fun registerOnSharedPreferenceChangeListener(
            listener: SharedPreferences.OnSharedPreferenceChangeListener?,
        ) = Unit

        override fun unregisterOnSharedPreferenceChangeListener(
            listener: SharedPreferences.OnSharedPreferenceChangeListener?,
        ) = Unit

        private inner class Editor : SharedPreferences.Editor {
            private val pending = mutableMapOf<String, Any?>()
            private val removals = mutableSetOf<String>()
            private var clearAll = false

            override fun putString(key: String, value: String?): SharedPreferences.Editor = apply {
                pending[key] = value
            }

            override fun putStringSet(
                key: String,
                values: MutableSet<String>?,
            ): SharedPreferences.Editor = apply { pending[key] = values }

            override fun putInt(key: String, value: Int): SharedPreferences.Editor = apply {
                pending[key] = value
            }

            override fun putLong(key: String, value: Long): SharedPreferences.Editor = apply {
                pending[key] = value
            }

            override fun putFloat(key: String, value: Float): SharedPreferences.Editor = apply {
                pending[key] = value
            }

            override fun putBoolean(key: String, value: Boolean): SharedPreferences.Editor = apply {
                pending[key] = value
            }

            override fun remove(key: String): SharedPreferences.Editor = apply {
                removals += key
            }

            override fun clear(): SharedPreferences.Editor = apply { clearAll = true }

            override fun commit(): Boolean {
                apply()
                return true
            }

            override fun apply() {
                if (clearAll) values.clear()
                removals.forEach { values.remove(it) }
                values.putAll(pending)
            }
        }
    }
}
