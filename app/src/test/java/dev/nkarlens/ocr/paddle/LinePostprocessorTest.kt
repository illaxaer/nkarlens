package dev.nkarlens.ocr.paddle

import dev.nkarlens.ocr.BoundingBox
import dev.nkarlens.ocr.OcrLine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LinePostprocessorTest {

    private fun line(
        text: String,
        l: Int = 400,
        t: Int = 400,
        r: Int = 500,
        b: Int = 450,
    ): OcrLine = OcrLine(text, 90, BoundingBox(l, t, r, b), emptyList())

    private fun process(vararg lines: OcrLine): List<OcrLine> =
        LinePostprocessor.postprocess(lines.toList(), 1000, 1000)

    @Test
    fun dropsQuantityFragments() {
        val result = process(
            line("1 է", 400, 400, 445, 430),
            line("1 ճ", 400, 500, 445, 530),
            line("1N", 400, 600, 435, 630),
            line("1x", 400, 700, 435, 730),
        )
        assertTrue(result.isEmpty())
    }

    @Test
    fun keepsPlainNumbers() {
        val result = process(line("250"), line("800"))
        assertEquals(listOf("250", "800"), result.map { it.text })
    }

    @Test
    fun keepsWordsAndParenthesizedText() {
        val result = process(line("Սուրճ Լատե"), line("(Տաք)"))
        assertEquals(listOf("Սուրճ Լատե", "(Տաք)"), result.map { it.text })
    }

    @Test
    fun keepsWideBoxQuantityLookalike() {
        val result = process(line("1x", 300, 400, 500, 450))
        assertEquals(listOf("1x"), result.map { it.text })
    }

    @Test
    fun emptyInputStaysEmpty() {
        assertTrue(process().isEmpty())
    }
}
