package dev.nkarlens.domain

import dev.nkarlens.ocr.BoundingBox
import dev.nkarlens.ocr.OcrBlock
import dev.nkarlens.ocr.OcrLine
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Решение 2026-11-25 (device round 3): вложенные 1-символьные блоки
 * существуют ещё ДО правки рамок — фильтр убирает их на уровне анализа.
 */
class NestedBlockFilterTest {
    private fun line(text: String, l: Int, t: Int, r: Int, b: Int) =
        OcrLine(text, 90, BoundingBox(l, t, r, b))

    @Test
    fun `single-char block inside another block bbox is dropped`() {
        val big = OcrBlock.fromLines(listOf(line("տեքստ", 100, 100, 400, 140)))
        val tiny = OcrBlock.fromLines(listOf(line("ր", 200, 110, 210, 130)))
        val kept = NestedBlockFilter.filter(listOf(big, tiny))
        assertEquals(listOf(big), kept)
    }

    @Test
    fun `standalone single-char block is kept`() {
        val lone = OcrBlock.fromLines(listOf(line("և", 700, 700, 710, 720)))
        assertEquals(listOf(lone), NestedBlockFilter.filter(listOf(lone)))
    }

    @Test
    fun `single-char block outside other blocks is kept`() {
        val big = OcrBlock.fromLines(listOf(line("տեքստ", 100, 100, 400, 140)))
        val lone = OcrBlock.fromLines(listOf(line("և", 700, 700, 710, 720)))
        assertEquals(listOf(big, lone), NestedBlockFilter.filter(listOf(big, lone)))
    }

    @Test
    fun `multi-char nested block is kept`() {
        val big = OcrBlock.fromLines(listOf(line("մեծ բլոկ", 100, 100, 400, 200)))
        val nested = OcrBlock.fromLines(listOf(line("ներս", 150, 130, 250, 160)))
        assertEquals(listOf(big, nested), NestedBlockFilter.filter(listOf(big, nested)))
    }

    @Test
    fun `partially overlapping single-char block is kept`() {
        val big = OcrBlock.fromLines(listOf(line("տեքստ", 100, 100, 400, 140)))
        // Торчит правым краем за пределы большого блока — не «целиком внутри».
        val partial = OcrBlock.fromLines(listOf(line("ր", 380, 120, 420, 135)))
        assertEquals(listOf(big, partial), NestedBlockFilter.filter(listOf(big, partial)))
    }
}
