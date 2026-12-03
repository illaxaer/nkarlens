package dev.nkarlens.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppBarPresentationTest {

    @Test fun fullModeShowsLanguageSegmentsAndOverflow() {
        val p = AppBarPresentationRules.of(lensActive = false)
        assertEquals(AppMode.FULL, p.mode)
        assertTrue(p.showLanguageSegments)
        assertTrue(p.showOverflow)
    }

    @Test fun lensModeKeepsLanguageSegmentsAndHidesOverflow() {
        val p = AppBarPresentationRules.of(lensActive = true)
        assertEquals(AppMode.LENS, p.mode)
        assertTrue(p.showLanguageSegments)
        assertFalse(p.showOverflow)
    }
}
