package dev.nkarlens.lens

import dev.nkarlens.common.AppLog
import dev.nkarlens.domain.LensOverlayItem
import dev.nkarlens.domain.LensState
import dev.nkarlens.domain.Language
import dev.nkarlens.text.TextNormalizer
import dev.nkarlens.translate.BlockTranslator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Orchestrates tap-to-translate for Lens. JVM-testable: no Android dependency.
 *
 * Two-phase contract:
 *  1. [markBusy] — synchronous; adds the id to [LensState.translatingIds] on the caller
 *     thread so the busy indicator renders within the same frame as the tap (< 100 ms).
 *  2. [translateAsync] — launches background work; first calls [StateAccessor.ensureTranslator]
 *     so a cold Lens start can still pull up the NMT engine, then under [engineMutex] invokes
 *     [BlockTranslator.translate] and [LensStateBuilder.applyTranslation].
 *     If the translator is missing after ensure the id is cleared.
 *
 * Exception policy: any non-cancellation failure clears the id and is logged (tag "LENS")
 * so the block never gets stuck showing "переводится…".
 */
class LensTapController(
    private val state: StateAccessor,
    private val engineMutex: Mutex,
    private val scope: CoroutineScope,
) {
    interface StateAccessor {
        fun getState(): LensState
        fun setState(value: LensState)
        fun getBlockTranslator(): BlockTranslator?
        /** Cold-start the translator if it hasn't been loaded yet. Safe to call repeatedly. */
        suspend fun ensureTranslator()
    }

    fun markBusy(item: LensOverlayItem) {
        state.setState(LensStateBuilder.markTranslating(state.getState(), item.id))
    }

    fun translateAsync(item: LensOverlayItem, target: Language): Job = scope.launch {
        try {
            // Ensure the translator is loaded before looking it up. The VM's ensureTranslator
            // handles its own mutex; we call it outside engineMutex.withLock to avoid nesting.
            state.ensureTranslator()
            val translator = state.getBlockTranslator()
            if (translator == null) {
                state.setState(LensStateBuilder.clearTranslating(state.getState(), item.id))
                return@launch
            }
            val translated = withContext(Dispatchers.Default) {
                engineMutex.withLock {
                    translator.translate(
                        id = item.id,
                        text = TextNormalizer.normalize(item.originalText),
                        confidence = 0,
                        bbox = item.bbox,
                        target = target,
                        receiptContext = false,
                        isProperNoun = item.isProperNoun,
                    )
                }
            }
            state.setState(LensStateBuilder.applyTranslation(state.getState(), translated))
        } catch (e: CancellationException) {
            state.setState(LensStateBuilder.clearTranslating(state.getState(), item.id))
            throw e
        } catch (e: Exception) {
            // Any failure from the translator or mutex must not leave the block stuck as busy.
            state.setState(LensStateBuilder.clearTranslating(state.getState(), item.id))
            AppLog.e("LENS", "tap translate failed id=${item.id}", e)
        }
    }
}
