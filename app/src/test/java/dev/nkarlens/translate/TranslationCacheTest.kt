package dev.nkarlens.translate

import dev.nkarlens.domain.Language
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class TranslationCacheTest {

    @Test
    fun putAndGet() {
        val cache = TranslationCache()
        cache.put("Բարեւ", Language.RU, "Привет")
        assertEquals("Привет", cache.get("Բարեւ", Language.RU))
    }

    @Test
    fun separatesTargetLanguages() {
        val cache = TranslationCache()
        cache.put("Բարեւ", Language.RU, "Привет")
        cache.put("Բարեւ", Language.EN, "Hello")
        assertEquals("Привет", cache.get("Բարեւ", Language.RU))
        assertEquals("Hello", cache.get("Բարեւ", Language.EN))
    }

    @Test
    fun evictsLeastRecentlyUsedEntry() {
        val cache = TranslationCache(maxEntries = 2)
        cache.put("a", Language.RU, "A")
        cache.put("b", Language.RU, "B")
        assertNotNull(cache.get("a", Language.RU))
        cache.put("c", Language.RU, "C")

        assertNotNull(cache.get("a", Language.RU))
        assertNull(cache.get("b", Language.RU))
        assertNotNull(cache.get("c", Language.RU))
    }

    @Test
    fun clearRemovesEverything() {
        val cache = TranslationCache()
        cache.put("a", Language.RU, "A")
        cache.clear()
        assertEquals(0, cache.size())
        assertNull(cache.get("a", Language.RU))
    }
}
