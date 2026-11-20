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
    fun synthesizeWordsNarrowBboxStaysInside() {
        // 5 words, 4 one-px gaps, but the line box is only 3 px wide:
        // every synthesized word box must stay inside the line bbox.
        val bbox = BoundingBox(10, 10, 13, 50)
        val words = PaddleOcrEngine.synthesizeWords("a b c d e", bbox, 77)
        assertEquals(5, words.size)
        for (word in words) {
            assertTrue("left ${word.bbox.left} < bbox left", word.bbox.left >= bbox.left)
            assertTrue("right ${word.bbox.right} > bbox right", word.bbox.right <= bbox.right)
            assertTrue("width ${word.bbox.width}", word.bbox.width >= 1)
        }
    }

    @Test
    fun synthesizeWordsZeroProportionalWidthStaysInside() {
        // available = 4 - 3 gaps = 1 px for 4 words: three proportional
        // widths round to zero. No zero-width boxes may leak out of that.
        val bbox = BoundingBox(10, 10, 14, 50)
        val words = PaddleOcrEngine.synthesizeWords("a b c d", bbox, 77)
        assertEquals(4, words.size)
        for (word in words) {
            assertTrue("left ${word.bbox.left} < bbox left", word.bbox.left >= bbox.left)
            assertTrue("right ${word.bbox.right} > bbox right", word.bbox.right <= bbox.right)
            assertTrue("width ${word.bbox.width}", word.bbox.width >= 1)
        }
    }

    @Test
    fun readingOrderComparatorBandsThenX() {
        // Production reading order: band of the vertical center
        // (BAND_HEIGHT px, half-up rounding), then x within a band.
        val a = BoundingBox(20, 20, 60, 58)   // centerY 39 -> band 1, centerX 40
        val b = BoundingBox(30, 22, 70, 60)   // centerY 41 -> band 1, centerX 50
        val c = BoundingBox(0, 0, 4, 2)        // centerY 1  -> band 0, centerX 2
        val d = BoundingBox(0, 40, 8, 80)      // centerY 60 -> band 2, centerX 4
        val cmp = PaddleOcrEngine.readingOrderComparator()
        assertTrue(cmp.compare(c, a) < 0)      // earlier band wins
        assertTrue(cmp.compare(a, d) < 0)
        assertTrue(cmp.compare(d, c) > 0)
        assertTrue(cmp.compare(a, b) < 0)      // same band -> x order
        assertTrue(cmp.compare(b, a) > 0)
        assertEquals(0, cmp.compare(a, a))
        val sorted = listOf(b, d, a, c).sortedWith(cmp)
        assertEquals(listOf(c, a, b, d), sorted)
    }
}
