package dev.nkarlens.lens

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FrameChangeDetectorTest {

    private val detector = FrameChangeDetector()
    private val grid = DoubleArray(16 * 12) { 0.5 }

    @Test
    fun firstCallReturnsTrue() {
        assertTrue(detector.isSignificantlyChanged(grid))
    }

    @Test
    fun identicalGridReturnsFalse() {
        detector.isSignificantlyChanged(grid)
        assertFalse(detector.isSignificantlyChanged(grid))
    }

    @Test
    fun smallShiftEverywhereReturnsFalse() {
        detector.isSignificantlyChanged(grid)
        val shifted = DoubleArray(grid.size) { grid[it] + 0.03 }
        assertFalse(detector.isSignificantlyChanged(shifted))
    }

    @Test
    fun singleCellLargeChangeReturnsTrue() {
        detector.isSignificantlyChanged(grid)
        val changed = grid.copyOf()
        changed[77] += 0.3
        assertTrue(detector.isSignificantlyChanged(changed))
    }

    @Test
    fun sharpSingleCellChangeDetectsAppearingText() {
        detector.isSignificantlyChanged(grid)
        val withText = grid.copyOf()
        withText[100] = 0.9
        assertTrue(detector.isSignificantlyChanged(withText))
    }

    @Test
    fun rejectedGridDoesNotBecomeReference() {
        detector.isSignificantlyChanged(grid)
        val drifted = grid.copyOf()
        drifted[42] += 0.03
        assertFalse(detector.isSignificantlyChanged(drifted))
        val settled = grid.copyOf()
        settled[42] += 0.06
        assertTrue(detector.isSignificantlyChanged(settled))
    }
}
