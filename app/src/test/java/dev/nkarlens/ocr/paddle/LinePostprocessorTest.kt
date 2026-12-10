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

    private fun processOn(imageWidth: Int, imageHeight: Int, vararg lines: OcrLine): List<OcrLine> =
        LinePostprocessor.postprocess(lines.toList(), imageWidth, imageHeight)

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
    fun dropsEdgeGarbageLine() {
        val result = process(line("4 YАОF384 7КАИXՏZxN", 50, 400, 550, 450))
        assertTrue(result.isEmpty())
    }

    @Test
    fun dropsIsolatedGarbageLine() {
        val result = process(
            line("эоэz14в9 оввв0633", 400, 400, 900, 450),
            line("Սուրճ Լատե", 400, 100, 900, 150),
            line("Սուրճ Լատե", 400, 800, 900, 850),
        )
        assertEquals(listOf("Սուրճ Լատե", "Սուրճ Լատե"), result.map { it.text })
    }

    @Test
    fun dropsInteriorSingleTokenGarbage() {
        val result = process(
            line("эоэz14в9", 400, 400, 900, 450),
            line("Սուրճ Լատե", 400, 460, 900, 490),
        )
        assertEquals(listOf("Սուրճ Լատե"), result.map { it.text })
    }

    @Test
    fun contentLineAtEdgeSurvives() {
        val result = process(line("SAՏ KOМMITAI 2 \"ԻԼԵՆԻՍ\" ՍՊԸ", 50, 400, 900, 450))
        assertEquals(1, result.size)
    }

    @Test
    fun keepsQuantityLikeWordWithNeighbors() {
        val result = process(
            line("Կոլա 1լ", 300, 500, 700, 550),
            line("Սուրճ Լատե", 300, 450, 700, 490),
            line("Սուրճ Լատե", 300, 560, 700, 600),
        )
        assertEquals(listOf("Կոլա 1լ", "Սուրճ Լատե", "Սուրճ Լատե"), result.map { it.text })
    }

    @Test
    fun serialTokensExemptGarbageLikeLines() {
        val result = process(line("эоэz14в9 794В1642", 50, 400, 900, 450))
        assertEquals(1, result.size)
    }

    @Test
    fun serialAndArmenianWordsAtEdgeSurvive() {
        val result = process(line("0оо01151 Շրջան", 50, 400, 900, 450))
        assertEquals(1, result.size)
    }

    @Test
    fun garbageInMiddleWithNeighborsSurvives() {
        val result = process(
            line("4 YАОF384 7КАИXՏZxN", 300, 500, 700, 550),
            line("Սուրճ Լատե", 300, 460, 700, 500),
            line("Սուրճ Լատե", 300, 550, 700, 590),
        )
        assertEquals(3, result.size)
    }

    @Test
    fun geometryIsScaleIndependent() {
        val large = processOn(
            4096, 2310,
            line("4 YАОF384 7КАИXՏZxN", 50, 900, 2000, 1000),
        )
        val small = processOn(
            960, 544,
            line("4 YАОF384 7КАИXՏZxN", 12, 212, 469, 235),
        )
        assertTrue(large.isEmpty())
        assertTrue(small.isEmpty())
    }

    @Test
    fun fixesHomoglyphThenJoinsAmountAndRebuildsWords() {
        val result = process(line("250 Հ, 400", 300, 400, 800, 450))
        assertEquals(listOf("250 2,400"), result.map { it.text })
        assertEquals("250 2,400", result.single().words.joinToString(" ") { it.text })
    }

    @Test
    fun fixesTimeLetterZero() {
        val result = process(line("21:о9"))
        assertEquals(listOf("21:09"), result.map { it.text })
    }

    @Test
    fun fixesLeadingOhBeforeLongDigits() {
        val result = process(line("Օ3547155"))
        assertEquals(listOf("03547155"), result.map { it.text })
    }

    @Test
    fun joinsAmountAfterSeparator() {
        val result = process(line("1, 350"))
        assertEquals(listOf("1,350"), result.map { it.text })
    }

    @Test
    fun fixesAmountLineStartingWithHomoglyph() {
        val result = process(line("Հ,400"), line("Հ, 400"))
        assertEquals(listOf("2,400", "2,400"), result.map { it.text })
    }

    @Test
    fun armenianWordsOutsideNumbersUntouched() {
        val result = process(line("Հուշիր"), line("Օրհերգ"))
        assertEquals(listOf("Հուշիր", "Օրհերգ"), result.map { it.text })
    }

    @Test
    fun r3JoinsAmountsNotDates() {
        val result = process(line("08.11. 2026 14:49"), line("18.11. 2026"))
        assertEquals(listOf("08.11. 2026 14:49", "18.11. 2026"), result.map { it.text })
    }

    @Test
    fun reverseHomoglyphsOutsideNumbersUntouched() {
        val result = process(line("Հ4ՀՀ"))
        assertEquals(listOf("Հ4ՀՀ"), result.map { it.text })
    }

    @Test
    fun taxpayerIdAcronymBeforeNumberUntouched() {
        val result = process(
            line("Հ43Հ 00471352"),
            line("Հ3Հ 00-71352"),
        )
        assertEquals(
            listOf("Հ43Հ 00471352", "Հ3Հ 00-71352"),
            result.map { it.text },
        )
    }

    @Test
    fun normalizesDigitHomoglyphsInsideNumericTokens() {
        val result = process(
            line("100 2о00 2000"),
            line("100 2o0 2o0"),
            line("100 2500 250"),
        )
        assertEquals(
            listOf("100 2000 2000", "100 200 200", "100 2500 250"),
            result.map { it.text },
        )
    }

    @Test
    fun stripsUnmatchedBracketInsideNumericToken() {
        val result = process(
            line("100 2000) 2000"),
            line("(250) 100"),
            line("1,00 2500 2500)"),
        )
        assertEquals(
            listOf("100 2000 2000", "(250) 100", "1,00 2500 2500"),
            result.map { it.text },
        )
    }

    @Test
    fun keepsItemTokensWithLettersUntouched() {
        val result = process(
            line("350702Огр 1,00"),
            line("Mojito 35 мл"),
            line("2 x Mojito"),
        )
        assertEquals(
            listOf("350702Огр 1,00", "Mojito 35 мл", "2 x Mojito"),
            result.map { it.text },
        )
    }

    @Test
    fun emptyInputStaysEmpty() {
        assertTrue(process().isEmpty())
    }
}
