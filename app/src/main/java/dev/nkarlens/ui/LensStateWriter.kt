package dev.nkarlens.ui

import dev.nkarlens.domain.LensStage
import dev.nkarlens.domain.LensState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Owns the lens [LensState] and gates writes by request generation.
 *
 * A lens/capture request calls [begin] to become the current writer; any
 * older request's [update] tokens are rejected, so a cancelled job cannot
 * revive its busy/error state on top of a newer request.
 */
class LensStateWriter(initial: LensState = LensState()) {
    private val lock = Any()
    private val mutableState = MutableStateFlow(initial)
    private var generation = 0L

    val state: StateFlow<LensState> = mutableState.asStateFlow()

    /** Starts a new request generation and returns its token. */
    fun begin(): Long = synchronized(lock) {
        generation += 1
        generation
    }

    fun currentToken(): Long = synchronized(lock) { generation }

    /** Applies [transform] only if [token] is still the current generation. */
    fun update(token: Long, transform: (LensState) -> LensState): Boolean = synchronized(lock) {
        if (token != generation) {
            false
        } else {
            mutableState.value = transform(mutableState.value)
            true
        }
    }

    fun current(): LensState = synchronized(lock) { mutableState.value }

    /** Writes without starting a new generation (tap controller path). */
    fun setCurrent(value: LensState) = synchronized(lock) {
        mutableState.value = value
    }

    /**
     * Starts a fresh Lens session. Drops plaques left from a previous session so
     * [dev.nkarlens.lens.LensStartupGate] sees no text and runs the first OCR
     * immediately instead of waiting for the 8-second normal throttle.
     */
    fun resetForFreshLens() = synchronized(lock) {
        generation += 1
        mutableState.value = LensState(stage = LensStage.STARTING)
    }

    /** Clears the overlay and invalidates every in-flight writer, including a capture. */
    fun clear() = synchronized(lock) {
        generation += 1
        mutableState.value = LensState()
    }
}
