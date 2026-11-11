package dev.nkarlens.tts

/**
 * Picks the best Armenian voice from a list of available voices.
 *
 * Selection order:
 * 1. Explicit [preferredVoiceName] + [preferredEngineId] match among Armenian voices.
 * 2. The preferred engine's Armenian voices, ranked like step 3 — a matching
 *    engine must not bypass the Eastern/Western and quality ranking.
 * 3. Any `hy` voice, ranked by engine (RHVoice, SherpaTTS, eSpeak NG, other),
 *    then quality descending, then name.
 * 4. Any `hyw` voice with the same ranking.
 * 5. `null`.
 *
 * Step 3 runs over all Armenian voices only when the preferred engine has no
 * Armenian voice at all.
 */
object ArmenianVoiceSelector {

    fun select(
        voices: List<TtsVoice>,
        preferredEngineId: String? = null,
        preferredVoiceName: String? = null,
    ): TtsVoice? {
        val armenian = voices.filter { it.isArmenian }
        if (armenian.isEmpty()) return null

        if (preferredVoiceName != null && preferredEngineId != null) {
            armenian.firstOrNull {
                it.name == preferredVoiceName && it.engineId == preferredEngineId
            }?.let { return it }
        }
        if (preferredEngineId != null) {
            val preferred = armenian.filter { it.engineId == preferredEngineId }
            if (preferred.isNotEmpty()) return rank(preferred)
        }

        return rank(armenian)
    }

    /** Ranks one engine's (or all) Armenian voices: Eastern first, then quality, then name. */
    private fun rank(voices: List<TtsVoice>): TtsVoice? {
        val ranked = voices.sortedWith(
            compareBy<TtsVoice> { engineRank(it.engineId) }
                .thenByDescending { it.quality }
                .thenBy { it.name },
        )
        return ranked.firstOrNull { it.locale.language == "hy" }
            ?: ranked.firstOrNull { it.locale.language == "hyw" }
    }

    private fun engineRank(id: String): Int {
        val lower = id.lowercase()
        return when {
            "rhvoice" in lower -> 0
            "sherpa" in lower -> 1
            "espeak" in lower -> 2
            else -> 3
        }
    }
}
