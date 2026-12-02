package dev.nkarlens.lens

import dev.nkarlens.domain.BlockStrategy
import dev.nkarlens.domain.LensOverlayItem
import dev.nkarlens.domain.LensState
import dev.nkarlens.domain.TranslatedBlock
import dev.nkarlens.ocr.BoundingBox
import dev.nkarlens.ocr.OcrBlock
import dev.nkarlens.ocr.OcrLine
import dev.nkarlens.ocr.OcrResult
import dev.nkarlens.ocr.OcrWord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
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

    private val imgW = 1000
    private val imgH = 1000

    /** Vertical column: h=200 > 1.8w, w=60 < 0.25*imgW. */
    private fun tall(left: Int) = BoundingBox.of(left = left, top = 100, width = 60, height = 200)

    /** Wide text line: w=300 > 1.5h, h=40 < 0.12*imgH. */
    private fun wide(top: Int) = BoundingBox.of(left = 100, top = top, width = 300, height = 40)

    private fun resultWith(detBoxes: List<BoundingBox>) = OcrResult(
        blocks = listOf(OcrBlock.fromLines(listOf(OcrLine.fromWords(listOf(OcrWord("a", 90, BoundingBox(0, 0, 1, 1))))))),
        imageWidth = imgW,
        imageHeight = imgH,
        detBoxes = detBoxes,
    )

    @Test
    fun sidewaysDetBoxesSetRotationHint() {
        val state = LensStateBuilder.build(resultWith(listOf(tall(10), tall(200))), emptyList())
        assertTrue(state.rotationHint)
    }

    @Test
    fun sidewaysHintIsSetEvenWithoutRecognizedBlocks() {
        val state = LensStateBuilder.build(
            OcrResult(imageWidth = imgW, imageHeight = imgH, detBoxes = listOf(tall(10), tall(200))),
            emptyList(),
        )
        assertTrue(state.rotationHint)
        assertTrue(state.items.isEmpty())
    }

    @Test
    fun wideDetBoxesDoNotSetRotationHint() {
        val state = LensStateBuilder.build(resultWith(listOf(wide(10), wide(60), wide(110))), emptyList())
        assertFalse(state.rotationHint)
    }

    @Test
    fun noDetBoxesDoNotSetRotationHint() {
        assertFalse(LensStateBuilder.build(resultWith(emptyList()), emptyList()).rotationHint)
    }

    @Test
    fun singleTallBoxIsBelowMinTall() {
        assertFalse(LensStateBuilder.build(resultWith(listOf(tall(10))), emptyList()).rotationHint)
    }

    @Test
    fun tallShareBelowThresholdDoesNotSetRotationHint() {
        // 2 tall of 10 boxes = 0.2 < TALL_SHARE 0.25
        val boxes = listOf(tall(10), tall(200)) + List(8) { wide(10 + it * 50) }
        assertFalse(LensStateBuilder.build(resultWith(boxes), emptyList()).rotationHint)
    }

    @Test
    fun isSidewaysUsesRotationGateThresholds() {
        assertTrue(LensStateBuilder.isSideways(listOf(tall(10), tall(200)), imgW, imgH))
        assertFalse(LensStateBuilder.isSideways(listOf(wide(10), wide(60)), imgW, imgH))
    }

    // --- Task 8: tap-to-translate translatingIds ---

    @Test
    fun buildDefaultTranslatingIdsEmpty() {
        val state = LensStateBuilder.build(OcrResult(), emptyList())
        assertEquals(emptySet<Int>(), state.translatingIds)
    }

    @Test
    fun buildPropagatesTranslatingIds() {
        val state = LensStateBuilder.build(
            OcrResult(),
            emptyList(),
            translatingIds = setOf(3, 7),
        )
        assertEquals(setOf(3, 7), state.translatingIds)
    }

    @Test
    fun markTranslatingAddsIdToEmpty() {
        val initial = LensState()
        val updated = LensStateBuilder.markTranslating(initial, 5)
        assertEquals(setOf(5), updated.translatingIds)
    }

    @Test
    fun markTranslatingAccumulatesIds() {
        val initial = LensState(translatingIds = setOf(1))
        val updated = LensStateBuilder.markTranslating(initial, 2)
        assertEquals(setOf(1, 2), updated.translatingIds)
    }

    @Test
    fun clearTranslatingRemovesId() {
        val initial = LensState(translatingIds = setOf(1, 2))
        assertEquals(setOf(2), LensStateBuilder.clearTranslating(initial, 1).translatingIds)
        assertEquals(setOf(1), LensStateBuilder.clearTranslating(initial, 2).translatingIds)
        assertEquals(
            emptySet<Int>(),
            LensStateBuilder.clearTranslating(LensState(translatingIds = setOf(9)), 9).translatingIds,
        )
    }

    @Test
    fun buildsItemsWithCorrectionCount() {
        val result = OcrResult(
            blocks = listOf(
                OcrBlock.fromLines(
                    listOf(OcrLine.fromWords(listOf(OcrWord("a", 90, BoundingBox(0, 0, 1, 1))))),
                ),
            ),
            imageWidth = 100,
            imageHeight = 200,
        )
        val translated = listOf(
            TranslatedBlock(
                id = 0,
                originalText = "ըմպելիք",
                translation = "напиток",
                confidence = 90,
                bbox = BoundingBox(1, 2, 3, 4),
                strategy = BlockStrategy.NMT_ONLY,
                correctionCount = 2,
            ),
        )
        val state = LensStateBuilder.build(result, translated)
        assertEquals(2, state.items.single().correctionCount)
    }

    @Test
    fun applyTranslationSubstitutesTextAndClearsId() {
        val item = LensOverlayItem(
            id = 4,
            bbox = BoundingBox(0, 0, 1, 1),
            words = emptyList(),
            originalText = "Բարև",
            translatedText = "Բարև", // untranslated fallback
            strategy = BlockStrategy.NMT_ONLY,
            isProperNoun = false,
        )
        val initial = LensState(items = listOf(item), translatingIds = setOf(4))
        val translated = TranslatedBlock(
            id = 4,
            originalText = "Բարև",
            translation = "Привет",
            confidence = 90,
            bbox = BoundingBox(0, 0, 1, 1),
            strategy = BlockStrategy.NMT_ONLY,
        )
        val result = LensStateBuilder.applyTranslation(initial, translated)
        assertEquals("Привет", result.items.single().translatedText)
        assertEquals(emptySet<Int>(), result.translatingIds)
    }

    @Test
    fun applyTranslationCarriesCorrectionCount() {
        val item = LensOverlayItem(
            id = 4,
            bbox = BoundingBox(0, 0, 1, 1),
            words = emptyList(),
            originalText = "Բարև",
            translatedText = "Բարև",
            strategy = BlockStrategy.NMT_ONLY,
            isProperNoun = false,
        )
        val initial = LensState(items = listOf(item), translatingIds = setOf(4))
        val translated = TranslatedBlock(
            id = 4,
            originalText = "Բարև",
            translation = "Привет",
            confidence = 90,
            bbox = BoundingBox(0, 0, 1, 1),
            strategy = BlockStrategy.NMT_ONLY,
            correctionCount = 1,
        )
        val result = LensStateBuilder.applyTranslation(initial, translated)
        assertEquals(1, result.items.single().correctionCount)
    }

    @Test
    fun applyTranslationFallsBackToOriginalWhenBlank() {
        val item = LensOverlayItem(
            id = 4,
            bbox = BoundingBox(0, 0, 1, 1),
            words = emptyList(),
            originalText = "Բարև",
            translatedText = "old",
            strategy = BlockStrategy.NMT_ONLY,
            isProperNoun = false,
        )
        val initial = LensState(items = listOf(item), translatingIds = setOf(4))
        val translated = TranslatedBlock(
            id = 4,
            originalText = "Բարև",
            translation = "", // blank -> fall back to original
            confidence = 90,
            bbox = BoundingBox(0, 0, 1, 1),
            strategy = BlockStrategy.NMT_ONLY,
        )
        val result = LensStateBuilder.applyTranslation(initial, translated)
        assertEquals("Բարև", result.items.single().translatedText)
        assertEquals(emptySet<Int>(), result.translatingIds)
    }

    @Test
    fun applyTranslationLeavesOtherItemsUntouched() {
        val a = LensOverlayItem(
            id = 1, bbox = BoundingBox(0, 0, 1, 1), words = emptyList(),
            originalText = "ա", translatedText = "а", strategy = BlockStrategy.NMT_ONLY, isProperNoun = false,
        )
        val b = LensOverlayItem(
            id = 2, bbox = BoundingBox(2, 2, 3, 3), words = emptyList(),
            originalText = "բ", translatedText = "б", strategy = BlockStrategy.NMT_ONLY, isProperNoun = false,
        )
        val initial = LensState(items = listOf(a, b), translatingIds = setOf(2))
        val translated = TranslatedBlock(
            id = 2, originalText = "բ", translation = "БББ", confidence = 80,
            bbox = BoundingBox(2, 2, 3, 3), strategy = BlockStrategy.NMT_ONLY,
        )
        val result = LensStateBuilder.applyTranslation(initial, translated)
        assertEquals("а", result.items[0].translatedText)
        assertEquals("БББ", result.items[1].translatedText)
    }

    // --- F3: carry contract (tested at builder level; carry map itself lives in VM) ---

    @Test
    fun carry_preserves_translation_across_rebuild_with_same_text() {
        // Simulates the F3 carry: a translated block is passed through the builder
        // with its translation already filled in, and the result preserves it.
        val bbox = BoundingBox(0, 0, 1, 1)
        val ocrBlock = OcrBlock.fromLines(listOf(OcrLine.fromWords(listOf(OcrWord("բ", 90, bbox)))))
        val result = OcrResult(
            blocks = listOf(ocrBlock),
            imageWidth = 100, imageHeight = 200,
        )
        // Carry fills in the translation before passing to build:
        val carried = listOf(
            TranslatedBlock(
                id = 0, originalText = "բ", translation = "б",
                confidence = 90, bbox = bbox, strategy = BlockStrategy.NMT_ONLY,
            ),
        )
        val state = LensStateBuilder.build(result, carried)
        assertEquals("б", state.items.single().translatedText)
    }

    @Test
    fun stale_translatingIds_dropped_when_text_changes() {
        // F3: when the text at a given id changes between frames, the translatingIds
        // for that id should be dropped (the pending result will be rejected by content check).
        // This test verifies the LensStateBuilder.clearTranslating seam works correctly.
        val initial = LensState(translatingIds = setOf(1, 2, 3))
        val cleared = LensStateBuilder.clearTranslating(initial, 2)
        assertEquals(setOf(1, 3), cleared.translatingIds)
    }
}
