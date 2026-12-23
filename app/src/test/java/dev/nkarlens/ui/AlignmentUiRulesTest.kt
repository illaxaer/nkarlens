package dev.nkarlens.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AlignmentUiRulesTest {
    @Test fun alignAvailableWhileBackgroundWorkIsBusy() {
        assertTrue(AlignmentUiRules.canOpenAlign(true, alignmentReady = true, lensActive = false, editActive = false, alignmentActive = false))
    }

    @Test fun alignRequiresImageAndExcludesLensEditAndOpenEditor() {
        assertFalse(AlignmentUiRules.canOpenAlign(false, true, false, false, false))
        assertFalse(AlignmentUiRules.canOpenAlign(true, true, true, false, false))
        assertFalse(AlignmentUiRules.canOpenAlign(true, true, false, true, false))
        assertFalse(AlignmentUiRules.canOpenAlign(true, true, false, false, true))
    }

    @Test fun alignUnavailableUntilAlignmentMetadataReady() {
        assertFalse(AlignmentUiRules.canOpenAlign(true, alignmentReady = false, lensActive = false, editActive = false, alignmentActive = false))
        assertFalse(AlignmentUiRules.canOpenAlign(false, alignmentReady = false, lensActive = false, editActive = false, alignmentActive = false))
    }


    @Test fun newPhotoAvailableDuringBackgroundOcrAndTranslation() {
        assertTrue(AlignmentUiRules.canChooseNewPhoto(false, false, false, alignmentBusy = false))
        assertFalse(AlignmentUiRules.canChooseNewPhoto(true, false, false, false))
        assertFalse(AlignmentUiRules.canChooseNewPhoto(false, true, false, false))
        assertFalse(AlignmentUiRules.canChooseNewPhoto(false, false, true, false))
        assertFalse(AlignmentUiRules.canChooseNewPhoto(false, false, false, true))
    }

    @Test fun resetAvailableWhileBackgroundWorkRuns() {
        assertTrue(AlignmentUiRules.canResetAlignment(true, false, false, false, alignmentBusy = false))
    }

    @Test fun resetRequiresAppliedAndNotAlignmentBusy() {
        assertFalse(AlignmentUiRules.canResetAlignment(false, false, false, false, false))
        assertFalse(AlignmentUiRules.canResetAlignment(true, true, false, false, false))
        assertFalse(AlignmentUiRules.canResetAlignment(true, false, true, false, false))
        assertFalse(AlignmentUiRules.canResetAlignment(true, false, false, true, false))
        assertFalse(AlignmentUiRules.canResetAlignment(true, false, false, false, true))
    }
}
