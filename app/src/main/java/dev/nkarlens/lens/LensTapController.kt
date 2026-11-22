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
 *
 * Verify policy (exact-or-similar): after the translation returns, the text at the
 * same positional id is re-read. Exact match → apply. Dissimilar text → discard
 * (would attach the wrong translation). Similar text (OCR wobble, per
 * [LensCarryMatcher.isSimilar]) → apply AND carry under the new key so the next
 * frame rebuild re-attaches the translation.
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
        /** F3: record a completed translation in the carry map (key = normalized text). */
        fun carryTranslation(normalizedText: String, translation: String) {}
    }

    fun markBusy(item: LensOverlayItem) {
        state.setState(LensStateBuilder.markTranslating(state.getState(), item.id))
    }

    fun translateAsync(item: LensOverlayItem, target: Language): Job = scope.launch {
        // Capture the expected text key at the time of the tap. When the frame rebuilds
        // before the translation returns, the item at the same positional id may now carry
        // different text — in that case we must NOT attach the stale translation to it.
        val expectedKey = TextNormalizer.toSingleLine(item.originalText)
        try {
            // Ensure the translator is loaded before lookinging it up. The VM's ensureTranslator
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
            // Verify that the item at this id still has the same text before applying.
            // A1/A3: tolerate OCR wobble — if the frame rebuilt with a SIMILAR text
            // (same content, a few case/substitution diffs) we APPLY the translation
            // and carry it under the NEW key so the next frame re-attaches. Dissimilar
            // text still discards: applying would show a translation for the wrong text.
            val current = state.getState()
            val currentItem = current.items.firstOrNull { it.id == item.id }
            val currentKey = currentItem?.let { TextNormalizer.toSingleLine(it.originalText) }
            if (currentKey != expectedKey) {
                val similar = currentKey != null && LensCarryMatcher.isSimilar(currentKey, expectedKey)
                if (!similar) {
                    // Text at this position changed while translation was in flight.
                    // Discard the result — applying it would show a translation for the wrong text.
                    state.setState(LensStateBuilder.clearTranslating(current, item.id))
                    AppLog.i("LENS", "tap result discarded: text changed at id=${item.id} " +
                        "(expected '${expectedKey.take(20)}', got '${currentKey?.take(20)}')")
                    return@launch
                }
                // Similar text: apply and carry under the new (current) key.
                state.setState(LensStateBuilder.applyTranslation(current, translated))
                state.carryTranslation(currentKey!!, translated.translation)
                return@launch
            }
            state.setState(LensStateBuilder.applyTranslation(current, translated))
            // F3: record in carry so the translation survives the next frame rebuild.
            state.carryTranslation(
                TextNormalizer.toSingleLine(item.originalText),
                translated.translation,
            )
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
