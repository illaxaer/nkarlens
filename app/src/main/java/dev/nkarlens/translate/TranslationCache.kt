package dev.nkarlens.translate

import dev.nkarlens.domain.Language

/** Small LRU cache so switching RU/EN back and forth does not re-run NMT. */
class TranslationCache(private val maxEntries: Int = 200) {

    private data class Key(val text: String, val target: Language, val beamSize: Int = 0)

    init {
        require(maxEntries > 0) { "maxEntries must be positive" }
    }

    private val entries = object : LinkedHashMap<Key, String>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Key, String>?): Boolean =
            size > maxEntries
    }

    @Synchronized
    fun get(text: String, target: Language, beamSize: Int = 0): String? =
        entries[Key(text, target, beamSize)]

    @Synchronized
    fun put(text: String, target: Language, translation: String, beamSize: Int = 0) {
        entries[Key(text, target, beamSize)] = translation
    }

    @Synchronized
    fun clear() {
        entries.clear()
    }

    @Synchronized
    fun size(): Int = entries.size
}
