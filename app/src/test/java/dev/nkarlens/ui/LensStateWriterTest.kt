package dev.nkarlens.ui

import dev.nkarlens.domain.LensState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
}
