package dev.nkarlens.lens

import dev.nkarlens.domain.BlockStrategy
import dev.nkarlens.domain.LensState
import dev.nkarlens.domain.TranslatedBlock
import dev.nkarlens.ocr.BoundingBox
import dev.nkarlens.ocr.OcrBlock
import dev.nkarlens.ocr.OcrLine
import dev.nkarlens.ocr.OcrResult
import dev.nkarlens.ocr.OcrWord
import org.junit.Assert.assertEquals
import org.junit.Test

class LensStateBuilderTest {

    @Test
    fun buildsItemsFromBlocksAndResult() {
        val bbox1 = BoundingBox(1, 2, 3, 4)
        val bbox2 = BoundingBox(5, 6, 7, 8)
        val w1 = OcrWord("a", 90, BoundingBox(0, 0, 1, 1))
        val w2 = OcrWord("b", 90, BoundingBox(2, 2, 3, 3))
        val w3 = OcrWord("c", 90, BoundingBox(4, 4, 5, 5))
        val line1 = OcrLine.fromWords(listOf(w1, w2))
        val line2 = OcrLine.fromWords(listOf(w3))
        val ocrBlock1 = OcrBlock.fromLines(listOf(line1))
        val ocrBlock2 = OcrBlock.fromLines(listOf(line2))
        val result = OcrResult(
            blocks = listOf(ocrBlock1, ocrBlock2),
            imageWidth = 100,
            imageHeight = 200,
        )
        val translated = listOf(
            TranslatedBlock(
                id = 0,
                originalText = "orig1",
                translation = "",
                confidence = 90,
                bbox = bbox1,
                strategy = BlockStrategy.NMT_ONLY,
                isProperNoun = false,
            ),
            TranslatedBlock(
                id = 1,
                originalText = "orig2",
                translation = "trans2",
                confidence = 80,
                bbox = bbox2,
                strategy = BlockStrategy.PARSER_ONLY,
                isProperNoun = true,
            ),
        )
        val state = LensStateBuilder.build(result, translated)
        assertEquals(2, state.items.size)
        assertEquals(bbox1, state.items[0].bbox)
        assertEquals(listOf(w1, w2), state.items[0].words)
        assertEquals("orig1", state.items[0].translatedText)
        assertEquals(bbox2, state.items[1].bbox)
        assertEquals(listOf(w3), state.items[1].words)
        assertEquals("trans2", state.items[1].translatedText)
        assertEquals(100, state.frameWidth)
        assertEquals(200, state.frameHeight)
    }

    @Test
    fun emptyResultReturnsDefaults() {
        assertEquals(LensState(), LensStateBuilder.build(OcrResult(), emptyList()))
    }
}
