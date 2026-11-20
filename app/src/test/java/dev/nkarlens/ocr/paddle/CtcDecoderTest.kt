package dev.nkarlens.ocr.paddle

import org.junit.Assert.assertEquals
import org.junit.Test

class CtcDecoderTest {

    private val dict = listOf("Ա", "բ")

    @Test
    fun blankThenCharThenBlankDecodesSingleChar() {
        val logits = floatArrayOf(
            1f, 0f, 0f, 0f,
            0f, 1f, 0f, 0f,
            1f, 0f, 0f, 0f,
        )
        val r = CtcDecoder(dict).decode(logits, 3)
        assertEquals("Ա", r.text)
        assertEquals(100, r.confidence)
    }

    @Test
    fun adjacentRepeatsCollapseToOne() {
        val logits = floatArrayOf(
            0f, 1f, 0f, 0f,
            0f, 1f, 0f, 0f,
        )
        val r = CtcDecoder(dict).decode(logits, 2)
        assertEquals("Ա", r.text)
    }

    @Test
    fun repeatsSeparatedByBlankStayDistinct() {
        val logits = floatArrayOf(
            0f, 1f, 0f, 0f,
            1f, 0f, 0f, 0f,
            0f, 1f, 0f, 0f,
        )
        val r = CtcDecoder(dict).decode(logits, 3)
        assertEquals("ԱԱ", r.text)
    }

    @Test
    fun spaceClassProducesSpaceInText() {
        val logits = floatArrayOf(
            0f, 0f, 0f, 1f,
        )
        val r = CtcDecoder(dict).decode(logits, 1)
        assertEquals(" ", r.text)
    }

    @Test
    fun allBlankYieldsEmptyTextAndZeroConfidence() {
        val logits = floatArrayOf(
            1f, 0f, 0f, 0f,
            1f, 0f, 0f, 0f,
        )
        val r = CtcDecoder(dict).decode(logits, 2)
        assertEquals("", r.text)
        assertEquals(0, r.confidence)
    }

    @Test
    fun confidenceIsMeanProbOfNonBlankSteps() {
        val logits = floatArrayOf(
            0.1f, 0.8f, 0.05f, 0.05f,
            0.1f, 0.8f, 0.05f, 0.05f,
        )
        val r = CtcDecoder(dict).decode(logits, 2)
        assertEquals(80, r.confidence)
    }

    @Test
    fun degenerateEmptyInputDoesNotCrash() {
        val r = CtcDecoder(dict).decode(floatArrayOf(), 0)
        assertEquals("", r.text)
        assertEquals(0, r.confidence)
    }
}
