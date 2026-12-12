package dev.nkarlens.ui

import dev.nkarlens.domain.BlockStrategy
import dev.nkarlens.domain.TranslatedBlock
import dev.nkarlens.ocr.BoundingBox
import dev.nkarlens.translate.BlockTranslator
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
    fun blockWithDefaultBeamIsRefinable() {
        assertEquals(AccurateButtonState.ENABLED, accurateButtonState(block(0), emptySet(), null))
    }

    @Test
    fun accuratePassIsHidden() {
        val ready = block(1).copy(accuratePass = true)
        assertEquals(AccurateButtonState.HIDDEN, accurateButtonState(ready, emptySet(), null))
    }

    @Test
    fun transliteratedBlockIsNotRefinable() {
        val t = block(1).copy(strategy = BlockStrategy.TRANSLITERATED)
        assertEquals(AccurateButtonState.DISABLED, accurateButtonState(t, emptySet(), null))
    }

    @Test
    fun nonNmtDisabled() {
        val t = block(0).copy(strategy = BlockStrategy.TRANSLITERATED)
        assertEquals(AccurateButtonState.DISABLED, accurateButtonState(t, emptySet(), null))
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
    fun allNmtBeamsAreRefinable() {
        for (beam in 0..4) {
            assertEquals(
                "beam $beam",
                AccurateButtonState.ENABLED,
                accurateButtonState(block(beam), emptySet(), null),
            )
        }
    }

    @Test
    fun accurateBeamUsesFourForHybridAndEightOtherwise() {
        assertEquals(4, BlockTranslator.accurateBeamFor(1, hybrid = true))
        assertEquals(4, BlockTranslator.accurateBeamFor(4, hybrid = true))
        assertEquals(8, BlockTranslator.accurateBeamFor(4, hybrid = false))
        assertEquals(8, BlockTranslator.accurateBeamFor(0, hybrid = false))
    }
}
