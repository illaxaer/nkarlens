package dev.nkarlens.ui

import dev.nkarlens.domain.LensOverlayItem
import dev.nkarlens.domain.LensState

/**
 * Pure transforms and the composed refresh for the global target-language switch in Lens.
 *
 * Changing the translation target invalidates every plaque that already shows a
 * translation: the text is dropped back to the original and the id is scheduled
 * for a fresh tap pass in the new language. Plaques that are still untranslated
 * are untouched. [relaunchInNewLanguage] composes the transforms with the
 * cancellation and generation rules the ViewModel setLanguage relies on.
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

    /**
     * The lens branch of the ViewModel `setLanguage`: cancels every in-flight
     * tap, begins a new writer generation, resets the translated plaques and
     * relaunches exactly them via [relaunch] in the new language.
     */
    fun relaunchInNewLanguage(
        jobs: JobCoordinator,
        writer: LensStateWriter,
        relaunch: (LensOverlayItem) -> Unit,
    ) {
        val current = writer.current()
        val ids = translatedIds(current)
        // Old-target tap results must not win the race with the re-run. Begin a
        // new generation even when no plaque is translated yet: an in-flight tap
        // on an untranslated block must not apply its old-target result either.
        jobs.cancelTap()
        val token = writer.begin()
        // Cancelled taps can no longer clear their own busy ids (their token is
        // stale), so clear every busy id before re-marking the retranslated ones.
        writer.update(token) {
            reset(it, ids).copy(translatingIds = emptySet())
        }
        current.items
            .filter { it.id in ids }
            .forEach(relaunch)
    }
}
