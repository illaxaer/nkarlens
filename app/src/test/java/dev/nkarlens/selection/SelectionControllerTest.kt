package dev.nkarlens.selection

import dev.nkarlens.ocr.BoundingBox
import dev.nkarlens.ocr.OcrLine
import dev.nkarlens.ocr.OcrWord
import dev.nkarlens.ui.Transform
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SelectionControllerTest {

    private fun line(vararg words: OcrWord): OcrLine = OcrLine.fromWords(words.toList())

    @Test
    fun tapInsideWordReturnsThatWord() {
        val word = OcrWord("hello", 90, BoundingBox(10, 10, 40, 30))
        val l = line(word)
        val c = SelectionController()
        c.setLines(listOf(l))
        val t = Transform(1f, 0f, 0f)
        assertEquals(word, c.wordAt(15f, 15f, t))
    }

    @Test
    fun tapBetweenTwoLinesWithLargeGapReturnsNull() {
        val w1 = OcrWord("a", 90, BoundingBox(10, 10, 40, 20))
        val w2 = OcrWord("b", 90, BoundingBox(10, 200, 40, 210))
        val l1 = line(w1)
        val l2 = line(w2)
        val c = SelectionController()
        c.setLines(listOf(l1, l2))
        val t = Transform(1f, 0f, 0f)
        assertNull(c.wordAt(15f, 105f, t))
        assertNull(c.lineAt(15f, 105f, t))
    }

    @Test
    fun tapOnLine2MidGlyphHorizontallyReturnsCorrectWord() {
        val wA = OcrWord("foo", 90, BoundingBox(10, 200, 40, 210))
        val wB = OcrWord("bar", 90, BoundingBox(50, 200, 80, 210))
        val l = line(wA, wB)
        val c = SelectionController()
        c.setLines(listOf(l))
        val t = Transform(1f, 0f, 0f)
        // mid-glyph of second word horizontally (x=65), y inside line
        assertEquals(wB, c.wordAt(65f, 205f, t))
    }

    @Test
    fun emptyLinesReturnsNull() {
        val c = SelectionController()
        c.setLines(emptyList())
        val t = Transform(1f, 0f, 0f)
        assertNull(c.wordAt(5f, 5f, t))
        assertNull(c.lineAt(5f, 5f, t))
    }
}
