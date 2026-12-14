package dev.nkarlens.ui

import dev.nkarlens.domain.BlockStrategy
import dev.nkarlens.domain.LensOverlayItem
import dev.nkarlens.domain.LensStage
import dev.nkarlens.domain.LensState
import dev.nkarlens.lens.LensStartupGate
import dev.nkarlens.lens.StartupDecision
import dev.nkarlens.ocr.BoundingBox
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LensStateWriterTest {
    @Test
    fun staleTokenCannotWrite() {
        val writer = LensStateWriter()
        val old = writer.begin()
        writer.begin()
        assertFalse(writer.update(old) { it.copy(busy = true) })
        assertEquals(false, writer.current().busy)
    }

    @Test
    fun currentTokenWrites() {
        val writer = LensStateWriter()
        val token = writer.begin()
        assertTrue(writer.update(token) { it.copy(busy = true) })
        assertTrue(writer.current().busy)
    }

    @Test
    fun beginInvalidatesPreviousToken() {
        val writer = LensStateWriter()
        val first = writer.begin()
        val second = writer.begin()
        assertFalse(writer.update(first) { it.copy(isCapture = true) })
        assertTrue(writer.update(second) { it.copy(isCapture = true) })
    }

    @Test
    fun setCurrentWritesWithoutNewGeneration() {
        val writer = LensStateWriter()
        val token = writer.begin()
        writer.setCurrent(LensState(busy = true))
        assertTrue(writer.current().busy)
        assertTrue(writer.update(token) { it.copy(busy = false) })
    }

    @Test
    fun freshLensSessionDropsStaleOverlayBeforeStartupGate() {
        val writer = LensStateWriter()
        val staleItem = LensOverlayItem(
            id = 1,
            bbox = BoundingBox(0, 0, 10, 10),
            words = emptyList(),
            originalText = "Բարև",
            translatedText = "Привет",
            strategy = BlockStrategy.NMT_ONLY,
            isProperNoun = false,
        )
        val token = writer.begin()
        writer.update(token) { it.copy(items = listOf(staleItem)) }

        val staleGate = LensStartupGate(nowMs = { 0L })
        assertEquals(
            StartupDecision.ENTER_NORMAL,
            staleGate.decide(writer.current().items.isNotEmpty()),
        )

        writer.resetForFreshLens()

        assertTrue(writer.current().items.isEmpty())
        val freshGate = LensStartupGate(nowMs = { 0L })
        assertEquals(
            StartupDecision.OCR_STARTUP,
            freshGate.decide(writer.current().items.isNotEmpty()),
        )
    }

    @Test
    fun clearResetsStateAndRejectsLateWrites() {
        val writer = LensStateWriter()
        val token = writer.begin()
        writer.update(token) { it.copy(busy = true, noText = true) }

        writer.clear()

        assertFalse(writer.current().busy)
        assertFalse(writer.current().noText)
        assertFalse(writer.update(token) { it.copy(busy = true) })
        assertFalse(writer.current().busy)
    }

    @Test
    fun freshLensStartsInStartingStage() {
        val writer = LensStateWriter()
        writer.resetForFreshLens()
        assertEquals(LensStage.STARTING, writer.current().stage)
    }

    @Test
    fun clearDropsStage() {
        val writer = LensStateWriter()
        writer.resetForFreshLens()
        writer.clear()
        assertNull(writer.current().stage)
    }

    @Test
    fun defaultStageIsNull() {
        assertNull(LensState().stage)
    }

    @Test
    fun staleProgressCannotChangeStage() {
        val writer = LensStateWriter()
        val old = writer.begin()
        writer.resetForFreshLens()
        assertFalse(writer.update(old) { it.copy(stage = LensStage.TEXT_FOUND) })
        assertEquals(LensStage.STARTING, writer.current().stage)
    }
}
