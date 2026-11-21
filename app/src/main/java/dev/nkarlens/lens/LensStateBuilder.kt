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

    fun build(result: OcrResult, blocks: List<TranslatedBlock>): LensState {
        val rotationHint = isSideways(result.detBoxes, result.imageWidth, result.imageHeight)
        if (result.blocks.isEmpty()) return LensState(rotationHint = rotationHint)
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
            rotationHint = rotationHint,
        )
    }
}
