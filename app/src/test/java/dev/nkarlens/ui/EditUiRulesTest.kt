package dev.nkarlens.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EditUiRulesTest {
    @Test fun editFramesAvailableWithZeroBlocksAfterAnalysisReady() {
        assertTrue(
            EditUiRules.canOpenFrames(
                hasImage = true,
                alignmentReady = true,
                lensActive = false,
                alignmentActive = false,
                alignmentBusy = false,
                busy = false,
                translating = false,
            ),
        )
    }

    @Test fun editFramesAvailableDuringBackgroundTranslation() {
        assertTrue(
            EditUiRules.canOpenFrames(
                hasImage = true,
                alignmentReady = true,
                lensActive = false,
                alignmentActive = false,
                alignmentBusy = false,
                busy = true,
                translating = true,
            ),
        )
    }

    @Test fun editFramesNeedReadyImageAndFreeForeground() {
        assertFalse(EditUiRules.canOpenFrames(false, true, false, false, false, false, false))
        assertFalse(EditUiRules.canOpenFrames(true, false, false, false, false, false, false))
        assertFalse(EditUiRules.canOpenFrames(true, true, true, false, false, false, false))
        assertFalse(EditUiRules.canOpenFrames(true, true, false, true, false, false, false))
        assertFalse(EditUiRules.canOpenFrames(true, true, false, false, true, false, false))
        assertFalse(EditUiRules.canOpenFrames(true, true, false, false, false, true, false))
    }
}
