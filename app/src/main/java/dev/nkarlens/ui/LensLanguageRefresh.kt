package dev.nkarlens.ui

import dev.nkarlens.domain.LensState

/**
 * Pure transform for the global target-language switch in Lens.
 *
 * Changing the translation target invalidates every plaque that already shows a
 * translation: the text is dropped back to the original and the id is scheduled
 * for a fresh tap pass in the new language. Plaques that are still untranslated
 * are untouched.
 */
object LensLanguageRefresh {

    /** Ids of items whose plaque currently shows a translation different from the original. */
    fun translatedIds(state: LensState): Set<Int> =
        state.items
            .filter { it.translatedText.isNotBlank() && it.translatedText != it.originalText }
            .map { it.id }
            .toSet()

    /**
     * Drops the stale translation for [ids], resets the per-item correction
     * counter and clears their busy marker so the new pass can mark them again.
     * Geometry, words and strategy are never touched.
     */
    fun reset(state: LensState, ids: Set<Int>): LensState {
        if (ids.isEmpty()) return state
        return state.copy(
            items = state.items.map { item ->
                if (item.id in ids) {
                    item.copy(
                        translatedText = item.originalText,
                        correctionCount = 0,
                    )
                } else {
                    item
                }
            },
            translatingIds = state.translatingIds - ids,
        )
    }
}
