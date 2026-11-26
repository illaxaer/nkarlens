package dev.nkarlens.text

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SentenceSplitterTest {

    @Test
    fun emptyInputReturnsEmpty() {
        assertEquals(emptyList<String>(), SentenceSplitter.split(""))
        assertEquals(emptyList<String>(), SentenceSplitter.split("   \n  "))
    }

    @Test
    fun singleChunkWithoutPunctuationStaysOne() {
        assertEquals(listOf("Բարեւ ինչպես եք"), SentenceSplitter.split("Բարեւ ինչպես եք"))
    }

    @Test
    fun splitsAfterPeriodKeepingSeparator() {
        assertEquals(
            listOf("Առաջին նախադասություն.", "Երկրորդ նախադասություն."),
            SentenceSplitter.split("Առաջին նախադասություն. Երկրորդ նախադասություն."),
        )
    }

    @Test
    fun splitsAfterAllTerminators() {
        assertEquals(
            listOf("Ա!", "Բ?", "Գ…", "Դ;", "Ե:"),
            SentenceSplitter.split("Ա! Բ? Գ… Դ; Ե:"),
        )
    }

    @Test
    fun doesNotSplitTime() {
        assertEquals(
            listOf("Ժամը 18:30 է:"),
            SentenceSplitter.split("Ժամը 18:30 է:"),
        )
    }

    @Test
    fun abbreviationWithLowercaseDoesNotSplit() {
        assertEquals(
            listOf("պրոֆ. սմիթ եկավ"),
            SentenceSplitter.split("պրոֆ. սմիթ եկավ"),
        )
    }

    @Test
    fun newlineWithoutTerminatorSkleykaWhenNextLowercase() {
        assertEquals(
            listOf("առաջին տող երկրորդ տող"),
            SentenceSplitter.split("առաջին տող\nերկրորդ տող"),
        )
    }

    @Test
    fun newlineWithoutTerminatorCutsWhenNextCapital() {
        assertEquals(
            listOf("առաջին տող", "Երկրորդ տող"),
            SentenceSplitter.split("առաջին տող\nԵրկրորդ տող"),
        )
    }

    @Test
    fun newlineWithoutTerminatorCutsBeforeBullet() {
        assertEquals(
            listOf("առաջին տող", "• երկրորդ տող"),
            SentenceSplitter.split("առաջին տող\n• երկրորդ տող"),
        )
    }

    @Test
    fun bulletAtLineStartStartsNewChunk() {
        assertEquals(
            listOf("Առաջին.", "• երկրորդ", "— երրորդ"),
            SentenceSplitter.split("Առաջին.\n• երկրորդ\n— երրորդ"),
        )
    }

    @Test
    fun trailingDotTailDropped() {
        assertEquals(
            listOf("Առաջին."),
            SentenceSplitter.split("Առաջին.\n"),
        )
    }

    @Test
    fun closingQuotesAbsorbed() {
        assertEquals(
            listOf("Ասաց «բարեւ».", "Հաջորդը."),
            SentenceSplitter.split("Ասաց «բարեւ». Հաջորդը."),
        )
    }

    @Test
    fun thesisLinesFromUserPhoto() {
        val text = "Հայաստան\nՀանրապետություն\nԵրևան քաղաք"
        assertEquals(
            listOf("Հայաստան", "Հանրապետություն", "Երևան քաղաք"),
            SentenceSplitter.split(text),
        )
    }

    @Test
    fun armernianFullStopNormalizedVariant() {
        // raw Armenian full stop
        assertEquals(
            listOf("Բարեւ։", "Շնորհակալություն։"),
            SentenceSplitter.split("Բարեւ։ Շնորհակալություն։"),
        )
    }

    @Test
    fun proseDigitContinuationGlued() {
        assertEquals(listOf("Նա գնեց 5 կգ խնձոր"), SentenceSplitter.split("Նա գնեց\n5 կգ խնձոր"))
    }
    @Test
    fun lineSplitClockGlued() {
        assertEquals(listOf("Ժամը 18: 30 է"), SentenceSplitter.split("Ժամը 18:\n30 է"))
    }
    @Test
    fun lowercaseLabelDigitGlued() {
        assertEquals(listOf("Խինկալի Խաշած 2500 դրամ"), SentenceSplitter.split("Խինկալի Խաշած\n2500 դրամ"))
    }
    @Test
    fun capsLabelDigitCut() {
        val chunks = SentenceSplitter.splitDetailed("ՀԱՍՏԱՏՎԱԾ Է\n5 կգ")
        assertEquals(listOf("ՀԱՍՏԱՏՎԱԾ Է", "5 կգ"), chunks.map { it.text })
        assertTrue(chunks[1].lineBreak)
    }
    @Test
    fun capsLabelParenCut() {
        assertEquals(listOf("ԿՈՄԻՏԱՍ ՊՈ", "(15) 219"), SentenceSplitter.split("ԿՈՄԻՏԱՍ ՊՈ\n(15) 219"))
    }
}