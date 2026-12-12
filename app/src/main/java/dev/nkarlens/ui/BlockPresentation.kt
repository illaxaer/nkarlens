package dev.nkarlens.ui

import dev.nkarlens.domain.Language
import dev.nkarlens.domain.TranslatedBlock
import dev.nkarlens.domain.UiState
import dev.nkarlens.text.ArmenianTransliterator
import dev.nkarlens.text.TransliterationTarget
import dev.nkarlens.text.supportsTransliteration

/** Actions available in the block card overflow menu. */
enum class BlockMenuAction { EDIT, COPY, TRANSLITERATE, DELETE }

/**
 * Translation cards always offer edit/copy. A translated card can also be
 * removed. Readable transliteration is an English-reader aid only; RU cards
 * show the normal translation and therefore do not offer it.
 */
fun blockMenuActions(
    block: TranslatedBlock,
    language: Language = Language.EN,
): List<BlockMenuAction> =
    if (block.translation.isBlank()) {
        listOf(BlockMenuAction.EDIT, BlockMenuAction.COPY)
    } else if (language.supportsTransliteration) {
        listOf(
            BlockMenuAction.EDIT,
            BlockMenuAction.COPY,
            BlockMenuAction.TRANSLITERATE,
            BlockMenuAction.DELETE,
        )
    } else {
        listOf(
            BlockMenuAction.EDIT,
            BlockMenuAction.COPY,
            BlockMenuAction.DELETE,
        )
    }

/**
 * Card text: the translation normally, or the target-script transliteration of
 * the recognized Armenian while the card is toggled. An empty translation
 * falls back to the original.
 */
fun blockDisplayText(
    block: TranslatedBlock,
    transliterated: Boolean,
    target: TransliterationTarget,
): String = if (transliterated && block.translation.isNotBlank()) {
    ArmenianTransliterator.transliterate(block.originalText, target)
} else {
    block.translation.ifBlank { block.originalText }
}

/** Toggles per-card transliteration without touching translation state. */
fun UiState.withTransliterationToggled(id: Int): UiState = copy(
    transliteratedIds = if (id in transliteratedIds) {
        transliteratedIds - id
    } else {
        transliteratedIds + id
    },
)

/** Removes a block and every per-block reference kept in the UI state. */
fun UiState.withBlockDeleted(id: Int): UiState = copy(
    blocks = blocks.filterNot { it.id == id },
    translatingIds = translatingIds - id,
    accurateBlockId = accurateBlockId?.takeUnless { it == id },
    transliteratedIds = transliteratedIds - id,
)
