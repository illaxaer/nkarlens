package dev.nkarlens.spell

import android.content.res.AssetManager

/** Exact membership check for words that must never be corrected. */
interface ProtectedWords {
    fun contains(word: String): Boolean
}

/** Union of several protected-word sources (edge, homoglyph, service, brands, names). */
class CompositeProtectedWords(
    private val delegates: List<ProtectedWords>,
) : ProtectedWords {
    override fun contains(word: String): Boolean = delegates.any { it.contains(word) }

    companion object {
        fun fromAssets(assets: AssetManager, paths: List<String>): CompositeProtectedWords {
            val delegates = paths.mapNotNull { path ->
                runCatching { FrontCodedWords.fromAsset(assets, path) }.getOrNull()
            }
            return CompositeProtectedWords(delegates)
        }
    }
}
