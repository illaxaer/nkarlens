package dev.nkarlens.domain

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UiStateInstallTest {
    @Test
    fun installIsDisabledWhileModelIsInstalling() {
        assertFalse(UiState(installingModel = true).installModelEnabled)
    }

    @Test
    fun installIsEnabledOtherwise() {
        assertTrue(UiState(installingModel = false).installModelEnabled)
    }
}
