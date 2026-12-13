package dev.nkarlens.lens

import dev.nkarlens.domain.LensOverlayItem

/**
 * True when the plaque already shows a real translation rather than the
 * original-text fallback that [dev.nkarlens.lens.LensStateBuilder] writes into
 * [LensOverlayItem.translatedText] for untranslated blocks.
 */
val LensOverlayItem.hasTranslation: Boolean
    get() = translatedText.isNotBlank() && translatedText != originalText

/**
 * A tap starts a Lens translation only when this block has no translation yet
 * and is not already in flight. Re-tapping a ready plaque must not throw the
 * finished translation away and start the 7–10 second NMT pass again.
 */
fun shouldTranslateLens(item: LensOverlayItem, translatingIds: Set<Int>): Boolean =
    item.id !in translatingIds && !item.hasTranslation
