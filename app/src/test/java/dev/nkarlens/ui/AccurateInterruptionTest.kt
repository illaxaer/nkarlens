package dev.nkarlens.ui

import dev.nkarlens.domain.BlockStrategy
import dev.nkarlens.domain.TranslatedBlock
import dev.nkarlens.domain.UiState
import dev.nkarlens.ocr.BoundingBox
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AccurateInterruptionTest {

    private fun block(id: Int, translation: String) = TranslatedBlock(
        id = id,
        originalText = "orig",
        translation = translation,
        confidence = 95,
        bbox = BoundingBox(0, 0, 10, 10),
        strategy = BlockStrategy.NMT_ONLY,
        beamUsed = 1,
    )

    @Test
    fun accurateInFlightRequiresCancelOnEditEvenWhenBusyIsFalse() {
        val state = UiState(
            blocks = listOf(block(7, "partial")),
            busy = false,
            accurateBlockId = 7,
        )
        assertTrue(AccurateInterruption.mustCancelOnEdit(state))
    }

    @Test
    fun noAccuratePassDoesNotRequireCancelOnEdit() {
        assertFalse(AccurateInterruption.mustCancelOnEdit(UiState(accurateBlockId = null)))
    }

    @Test
    fun interruptedAccurateRestoresPrePassTranslationAndClearsGuard() {
        val state = UiState(
            blocks = listOf(block(7, "первая вторая"), block(8, "другая")),
            accurateBlockId = 7,
        )
        val restored = AccurateInterruption.restore(state, 7, "полный перевод")
        assertEquals("полный перевод", restored.blocks.first { it.id == 7 }.translation)
        assertEquals(1, restored.blocks.first { it.id == 7 }.beamUsed)
        assertEquals("другая", restored.blocks.first { it.id == 8 }.translation)
        assertNull(restored.accurateBlockId)
    }

    @Test
    fun interruptedAccurateWithForeignIdKeepsNewPassGuard() {
        val state = UiState(blocks = listOf(block(7, "первая вторая")), accurateBlockId = 7)
        val restored = AccurateInterruption.restore(state, 99, "ignored")
        assertEquals("первая вторая", restored.blocks.single().translation)
        // A stale pass must not clear the guard of a newer one (verification minor 2, 2026-12-01).
        assertEquals(7, restored.accurateBlockId)
    }
}
