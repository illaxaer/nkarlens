package dev.nkarlens.tts

/**
 * Picks the best Armenian voice from a list of available voices.
 *
 * Selection order:
 * 1. Explicit [preferredVoiceName] + [preferredEngineId] match among Armenian voices.
 * 2. Explicit [preferredEngineId] match among Armenian voices.
 * 3. Any `hy` voice, ranked by engine (RHVoice, SherpaTTS, eSpeak NG, other),
 *    then quality descending, then name.
 * 4. Any `hyw` voice with the same ranking.
 * 5. `null`.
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
            armenian.firstOrNull { it.engineId == preferredEngineId }?.let { return it }
        }

        val ranked = armenian.sortedWith(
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
