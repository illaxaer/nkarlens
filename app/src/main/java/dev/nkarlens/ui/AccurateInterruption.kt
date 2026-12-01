package dev.nkarlens.ui

import dev.nkarlens.domain.UiState

/**
 * Decisions for interrupting a manual «Точнее» pass.
 *
 * Kept free of Android classes so the rules are unit-testable on the JVM: the ViewModel only
 * needs Android for application strings and SharedPreferences, while these decisions do not.
 */
object AccurateInterruption {

    /**
     * Entering frame edit must cancel an in-flight accurate pass even when [UiState.busy] is
     * false — the accurate pass deliberately does not set busy so normal translation cards
     * stay editable. Without this check «Править рамки» would let the pass keep publishing
     * partial translations into a card that the edit commit later copies as unchanged.
     */
    fun mustCancelOnEdit(state: UiState): Boolean = state.accurateBlockId != null

    /**
     * Roll an interrupted pass back to the translation it started from and release the button
     * guard atomically, so queued progress callbacks cannot write into the card afterwards.
     */
    fun restore(state: UiState, id: Int, previousTranslation: String): UiState = state.copy(
        blocks = state.blocks.map {
            if (it.id == id) it.copy(translation = previousTranslation) else it
        },
        accurateBlockId = if (state.accurateBlockId == id) null else state.accurateBlockId,
    )
}
