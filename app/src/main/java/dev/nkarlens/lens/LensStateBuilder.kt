package dev.nkarlens.lens

import dev.nkarlens.domain.BlockStrategy
import dev.nkarlens.domain.LensOverlayItem
import dev.nkarlens.domain.LensState
import dev.nkarlens.domain.TranslatedBlock
import dev.nkarlens.ocr.BoundingBox
import dev.nkarlens.ocr.OcrResult
import dev.nkarlens.ocr.rotation.RotationGate

object LensStateBuilder {
    /**
     * Geometry-only sideways vote on raw det boxes, the same tall criterion the photo
     * RotationGate uses. Free: no probes, so it is safe on the live Lens frame path.
     */
    fun isSideways(detBoxes: List<BoundingBox>, imgW: Int, imgH: Int): Boolean {
        if (detBoxes.isEmpty()) return false
        val tall = detBoxes.count { RotationGate.isTall(it, imgW) }
        val tallShare = tall.toFloat() / detBoxes.size
        return tall >= RotationGate.MIN_TALL && tallShare >= RotationGate.TALL_SHARE
    }

    fun build(
        result: OcrResult,
        blocks: List<TranslatedBlock>,
        translatingIds: Set<Int> = emptySet(),
    ): LensState {
        val rotationHint = isSideways(result.detBoxes, result.imageWidth, result.imageHeight)
        if (result.blocks.isEmpty()) {
            return LensState(rotationHint = rotationHint, translatingIds = translatingIds)
        }
        val items = mutableListOf<LensOverlayItem>()
        blocks.forEachIndexed { index, block ->
            if (block.strategy == BlockStrategy.PASS_THROUGH) return@forEachIndexed
            val ocrBlock = result.blocks.getOrNull(index)
            val words = ocrBlock?.lines?.flatMap { it.words } ?: emptyList()
            items += LensOverlayItem(
                id = block.id,
                bbox = block.bbox,
                words = words,
                originalText = block.originalText,
                translatedText = block.translation.ifBlank { block.originalText },
                strategy = block.strategy,
                isProperNoun = block.isProperNoun,
                correctionCount = block.correctionCount,
            )
        }
        return LensState(
            items = items,
            frameWidth = result.imageWidth,
            frameHeight = result.imageHeight,
            rotationHint = rotationHint,
            translatingIds = translatingIds,
        )
    }

    /** Synchronously flip the busy indicator for [id] before any background work starts. */
    fun markTranslating(state: LensState, id: Int): LensState =
        state.copy(translatingIds = state.translatingIds + id)

    /** Drop [id] from the busy set (e.g. translator missing, cancellation). */
    fun clearTranslating(state: LensState, id: Int): LensState =
        state.copy(translatingIds = state.translatingIds - id)

    /**
     * Substitute the translated text for the matching item and clear the busy indicator.
     * Items that don't match [translated].id are left untouched.
     */
    fun applyTranslation(state: LensState, translated: TranslatedBlock): LensState {
        val newItems = state.items.map { item ->
            if (item.id == translated.id) {
                item.copy(
                    translatedText = translated.translation.ifBlank { item.originalText },
                    correctionCount = translated.correctionCount,
                )
            } else {
                item
            }
        }
        return state.copy(
            items = newItems,
            translatingIds = state.translatingIds - translated.id,
        )
    }
}
