package dev.nkarlens.lens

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
 *  2. [translateAsync] — launches background work; under [engineMutex] invokes
 *     [BlockTranslator.translate] and then [LensStateBuilder.applyTranslation].
 *     If the translator is missing the id is cleared immediately.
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
    }

    fun markBusy(item: LensOverlayItem) {
        state.setState(LensStateBuilder.markTranslating(state.getState(), item.id))
    }

    fun translateAsync(item: LensOverlayItem, target: Language): Job = scope.launch {
        try {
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
        }
    }
}
