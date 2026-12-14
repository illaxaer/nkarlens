package dev.nkarlens.ui

import dev.nkarlens.domain.LensStage
import dev.nkarlens.ocr.OcrProgress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LensStageProgressionTest {
    @Test
    fun detectionPromotesStartingToTextFound() {
        assertEquals(
            LensStage.TEXT_FOUND,
            nextLensStage(LensStage.STARTING, OcrProgress.Detected(3, 120), false),
        )
    }

    @Test
    fun emptyDetectionKeepsStartingStage() {
        assertEquals(
            LensStage.STARTING,
            nextLensStage(LensStage.STARTING, OcrProgress.Detected(0, 120), false),
        )
    }

    @Test
    fun armenianLinePromotesToArmenianFound() {
        assertEquals(
            LensStage.ARMENIAN_FOUND,
            nextLensStage(LensStage.TEXT_FOUND, OcrProgress.LineRecognized("Բարև"), false),
        )
    }

    @Test
    fun nonArmenianLineKeepsStage() {
        assertEquals(
            LensStage.TEXT_FOUND,
            nextLensStage(LensStage.TEXT_FOUND, OcrProgress.LineRecognized("123"), false),
        )
    }

    @Test
    fun stageNeverGoesBack() {
        assertEquals(
            LensStage.ARMENIAN_FOUND,
            nextLensStage(LensStage.ARMENIAN_FOUND, OcrProgress.Detected(5, 100), false),
        )
    }

    @Test
    fun itemsClearStage() {
        assertNull(
            nextLensStage(LensStage.ARMENIAN_FOUND, OcrProgress.Detected(1, 1), true),
        )
    }

    @Test
    fun emptyOcrReturnsToSearching() {
        assertEquals(LensStage.SEARCHING, stageAfterEmptyOcr(null, false))
        assertEquals(LensStage.SEARCHING, stageAfterEmptyOcr(LensStage.TEXT_FOUND, false))
        assertEquals(LensStage.SEARCHING, stageAfterEmptyOcr(LensStage.ARMENIAN_FOUND, false))
    }

    @Test
    fun emptyOcrKeepsStageWhenOverlayExists() {
        assertEquals(LensStage.TEXT_FOUND, stageAfterEmptyOcr(LensStage.TEXT_FOUND, true))
    }
}
