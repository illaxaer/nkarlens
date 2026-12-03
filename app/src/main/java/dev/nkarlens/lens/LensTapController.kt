package dev.nkarlens.lens

import dev.nkarlens.common.AppLog
import dev.nkarlens.domain.LensOverlayItem
import dev.nkarlens.domain.LensState
import dev.nkarlens.domain.Language
import dev.nkarlens.domain.TranslatedBlock
import dev.nkarlens.text.TextNormalizer
import dev.nkarlens.translate.BlockTranslator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Result of one tap-to-translate attempt, reported so the ViewModel can surface the install bar. */
enum class TapOutcome {
    APPLIED,
    MISSING_TRANSLATOR,
    DISCARDED,
    FAILED,
}

/**
 * Orchestrates tap-to-translate for Lens. JVM-testable: no Android dependency.
 *
 * Two-phase contract:
 *  1. [markBusy] — synchronous; adds the id to [LensState.translatingIds] on the caller
 *     thread so the busy indicator renders within the same frame as the tap (< 100 ms).
 *     It returns the generation token that the caller must pass to [translate].
 *  2. [translate] — suspending; first calls [StateAccessor.ensureTranslator] so a cold
 *     Lens start can still pull up the NMT engine, then under [engineMutex] invokes
 *     [BlockTranslator.translate] and [LensStateBuilder.applyTranslation].
 *     If the translator is missing after ensure the id is cleared.
 *
 * All state writes are gated by the token from [markBusy]. A newer lens request
 * (live frame, capture, or another tap) invalidates it, so this job cannot clear
 * the new request's busy state or attach a stale translation.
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
) {
    interface StateAccessor {
        fun current(): LensState
        fun currentToken(): Long
        fun update(token: Long, transform: (LensState) -> LensState): Boolean
        fun getBlockTranslator(): BlockTranslator?
        /** Whether the loaded translator has a healthy model for [target]. */
        fun isTranslationAvailable(target: Language): Boolean
        /** Cold-start the translator if it hasn't been loaded yet. Safe to call repeatedly. */
        suspend fun ensureTranslator()
        /** F3: record a completed translation in the carry map (key = normalized text). */
        fun carryTranslation(normalizedText: String, translated: TranslatedBlock) {}
    }

    fun markBusy(item: LensOverlayItem): Long {
        val token = state.currentToken()
        state.update(token) { LensStateBuilder.markTranslating(it, item.id) }
        return token
    }

    suspend fun translate(item: LensOverlayItem, target: Language, token: Long): TapOutcome {
        // Capture the expected text key at the time of the tap. When the frame rebuilds
        // before the translation returns, the item at the same positional id may now carry
        // different text — in that case we must NOT attach the stale translation to it.
        val startedMs = System.currentTimeMillis()
        val expectedKey = TextNormalizer.toSingleLine(item.originalText)
        try {
            // Ensure the translator is loaded before looking it up. The VM's ensureTranslator
            // handles its own mutex; we call it outside engineMutex.withLock to avoid nesting.
            state.ensureTranslator()
            val translator = state.getBlockTranslator()
            if (!state.isTranslationAvailable(target) || translator == null) {
                state.update(token) { LensStateBuilder.clearTranslating(it, item.id) }
                return TapOutcome.MISSING_TRANSLATOR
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
            AppLog.i(
                "LENS",
                "tap translated id=${item.id} target=${target.code} " +
                    "textMs=${System.currentTimeMillis() - startedMs}",
            )
            // Verify that the item at this id still has the same text before applying.
            // A1/A3: tolerate OCR wobble — if the frame rebuilt with a SIMILAR text
            // (same content, a few case/substitution diffs) we APPLY the translation
            // and carry it under the NEW key so the next frame re-attaches. Dissimilar
            // text still discards: applying would show a translation for the wrong text.
            val current = state.current()
            val currentItem = current.items.firstOrNull { it.id == item.id }
            val currentKey = currentItem?.let { TextNormalizer.toSingleLine(it.originalText) }
            if (currentKey != expectedKey) {
                val similar = currentKey != null && LensCarryMatcher.isSimilar(currentKey, expectedKey)
                if (!similar) {
                    // Text at this position changed while translation was in flight.
                    // Discard the result — applying it would show a translation for the wrong text.
                    state.update(token) { LensStateBuilder.clearTranslating(it, item.id) }
                    AppLog.i("LENS", "tap result discarded: text changed at id=${item.id} " +
                        "(expected '${expectedKey.take(20)}', got '${currentKey?.take(20)}')")
                    return TapOutcome.DISCARDED
                }
                // Similar text: apply and carry under the new (current) key.
                val applied = state.update(token) { LensStateBuilder.applyTranslation(it, translated) }
                if (applied) {
                    state.carryTranslation(currentKey!!, translated)
                }
                return if (applied) TapOutcome.APPLIED else TapOutcome.DISCARDED
            }
            val applied = state.update(token) { LensStateBuilder.applyTranslation(it, translated) }
            if (applied) {
                // F3: record in carry so the translation survives the next frame rebuild.
                state.carryTranslation(expectedKey, translated)
            }
            return if (applied) TapOutcome.APPLIED else TapOutcome.DISCARDED
        } catch (e: CancellationException) {
            state.update(token) { LensStateBuilder.clearTranslating(it, item.id) }
            throw e
        } catch (e: Exception) {
            // Any failure from the translator or mutex must not leave the block stuck as busy.
            state.update(token) { LensStateBuilder.clearTranslating(it, item.id) }
            AppLog.e("LENS", "tap translate failed id=${item.id}", e)
            return TapOutcome.FAILED
        }
    }
}
