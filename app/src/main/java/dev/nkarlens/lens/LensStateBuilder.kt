package dev.nkarlens.lens

import dev.nkarlens.domain.BlockStrategy
import dev.nkarlens.domain.LensOverlayItem
import dev.nkarlens.domain.LensState
import dev.nkarlens.domain.TranslatedBlock
import dev.nkarlens.ocr.OcrResult

object LensStateBuilder {
    fun build(result: OcrResult, blocks: List<TranslatedBlock>): LensState {
        if (result.blocks.isEmpty()) return LensState()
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
            )
        }
        return LensState(
            items = items,
            frameWidth = result.imageWidth,
            frameHeight = result.imageHeight,
        )
    }
}
