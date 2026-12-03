package dev.nkarlens.ui

import dev.nkarlens.domain.BlockStrategy
import dev.nkarlens.domain.TranslatedBlock
import dev.nkarlens.ocr.BoundingBox
import org.junit.Assert.assertEquals
import org.junit.Test

class AccurateButtonTest {

    private fun block(beam: Int) = TranslatedBlock(
        0, "orig", "перевод", 95, BoundingBox(0, 0, 1, 1), BlockStrategy.NMT_ONLY, beamUsed = beam,
    )

    @Test
    fun fastBlockShowsEnabled() {
        assertEquals(AccurateButtonState.ENABLED, accurateButtonState(block(1), emptySet(), null))
    }

    @Test
    fun beam2FastToo() {
        assertEquals(AccurateButtonState.ENABLED, accurateButtonState(block(2), emptySet(), null))
    }

    @Test
    fun accurateBlockDisabled() {
        assertEquals(AccurateButtonState.DISABLED, accurateButtonState(block(4), emptySet(), null))
    }

    @Test
    fun nonNmtDisabled() {
        assertEquals(AccurateButtonState.DISABLED, accurateButtonState(block(0), emptySet(), null))
    }

    @Test
    fun translatingBlockDisabled() {
        assertEquals(AccurateButtonState.DISABLED, accurateButtonState(block(1), setOf(0), null))
    }

    @Test
    fun ownAccurateRunDisabled() {
        assertEquals(AccurateButtonState.DISABLED, accurateButtonState(block(1), emptySet(), 0))
    }

    @Test
    fun translatedBlockNeverHidden() {
        val states = (0..4).map {
            accurateButtonState(block(it), emptySet(), null)
        }.toSet()
        assertEquals(
            setOf(AccurateButtonState.DISABLED, AccurateButtonState.ENABLED),
            states,
        )
    }
}
