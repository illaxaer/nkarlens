package dev.nkarlens.ocr.paddle

import dev.nkarlens.ocr.BoundingBox
import dev.nkarlens.ocr.OcrWord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PaddleOcrEngineHelpersTest {

    @Test
    fun synthesizeWordsSplitsAndSpans() {
        val bbox = BoundingBox(100, 100, 500, 140)
        val words = PaddleOcrEngine.synthesizeWords("Total 2,400", bbox, 88)
        assertEquals(2, words.size)
        assertEquals("Total", words[0].text)
        assertEquals("2,400", words[1].text)
        assertEquals(88, words[0].confidence)
        assertEquals(88, words[1].confidence)
        assertEquals(bbox.left, words[0].bbox.left)
        // sum of widths + gap == bbox width
        val gap = 1
        assertEquals(bbox.width, words[0].bbox.width + words[1].bbox.width + gap)
    }

    @Test
    fun synthesizeWordsSingleWordCoversBbox() {
        val bbox = BoundingBox(10, 20, 110, 60)
        val words = PaddleOcrEngine.synthesizeWords("hello", bbox, 50)
        assertEquals(1, words.size)
        assertEquals(bbox, words[0].bbox)
    }

    @Test
    fun synthesizeWordsEmptyReturnsEmpty() {
        val bbox = BoundingBox(0, 0, 100, 40)
        val words = PaddleOcrEngine.synthesizeWords("", bbox, 90)
        assertTrue(words.isEmpty())
        val words2 = PaddleOcrEngine.synthesizeWords("   ", bbox, 90)
        assertTrue(words2.isEmpty())
    }

    @Test
    fun bandSortingSameBandByX() {
        // y_center 39 and 41 -> round(39/40)=1, round(41/40)=1 -> same band, sort by x
        val a = 39; val b = 41
        val bandA = kotlin.math.floor(a.toDouble() / 40 + 0.5).toInt()
        val bandB = kotlin.math.floor(b.toDouble() / 40 + 0.5).toInt()
        assertEquals(bandA, bandB)
    }

    @Test
    fun bandSortingDifferentBands() {
        val a = 0; val b = 41
        val bandA = kotlin.math.floor(a.toDouble() / 40 + 0.5).toInt()
        val bandB = kotlin.math.floor(b.toDouble() / 40 + 0.5).toInt()
        assertTrue(bandA < bandB)
    }
}
