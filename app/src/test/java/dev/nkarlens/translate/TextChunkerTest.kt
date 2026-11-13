package dev.nkarlens.translate

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TextChunkerTest {

    @Test
    fun shortTextIsSingleChunk() {
        assertEquals(listOf("Բարեւ"), TextChunker.chunk("Բարեւ"))
    }

    @Test
    fun blankTextIsEmpty() {
        assertTrue(TextChunker.chunk("   ").isEmpty())
    }

    @Test
    fun longTextSplitsUnderLimitAndPreservesContent() {
        val text = (1..20).joinToString(" ") { "Բարեւ, ինչպես եք։" }

        val chunks = TextChunker.chunk(text, maxChars = 80)

        assertTrue(chunks.size > 1)
        assertTrue(chunks.all { it.length <= 80 })
        assertEquals(text.normalized(), chunks.joinToString(" ").normalized())
    }

    @Test
    fun prefersSentenceBoundary() {
        val text = "Առաջին նախադասությունը։ Երկրորդ նախադասությունը։ Երրորդ նախադասությունը։"

        val chunks = TextChunker.chunk(text, maxChars = 30)

        assertTrue(chunks.first().endsWith("։"))
    }

    @Test
    fun hardSplitsWithoutSpaces() {
        val text = "ա".repeat(250)

        val chunks = TextChunker.chunk(text, maxChars = 100)

        assertEquals(3, chunks.size)
        assertTrue(chunks.all { it.length <= 100 })
        assertEquals(text, chunks.joinToString(""))
    }

    private fun String.normalized(): String = replace(Regex("\\s+"), " ").trim()
}
