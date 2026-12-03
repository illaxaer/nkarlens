package dev.nkarlens.ui

import android.content.SharedPreferences
import org.junit.Assert.assertEquals
import org.junit.Test

class UiLanguageStoreTest {

    @Test fun defaultsToRussianOnEmptyPrefs() {
        val store = UiLanguageStore(FakeSharedPreferences())
        assertEquals(UiLanguage.RU, store.load())
    }

    @Test fun savesAndLoadsEnglish() {
        val raw = FakeSharedPreferences()
        val store = UiLanguageStore(raw)
        store.save(UiLanguage.EN)

        assertEquals(UiLanguage.EN, store.load())
        assertEquals("en", raw.getString(UiLanguageStore.KEY, null))
    }

    @Test fun unknownStoredValueFallsBackToRussian() {
        val raw = FakeSharedPreferences()
        raw.edit().putString(UiLanguageStore.KEY, "de").apply()
        assertEquals(UiLanguage.RU, UiLanguageStore(raw).load())
    }

    @Test fun fileAndKeyAreStable() {
        assertEquals("settings", UiLanguageStore.FILE)
        assertEquals("ui_language", UiLanguageStore.KEY)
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
