package dev.nkarlens.spell

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

class FrontCodedWordsTest {

    private fun fixture(): FrontCodedWords {
        val bytes = checkNotNull(javaClass.getResourceAsStream("/spell/frontcoded-test.bin"))
            .use { it.readBytes() }
        return FrontCodedWords.fromBytes(bytes)
    }

    @Test
    fun `contains words across all blocks`() {
        val words = fixture()
        for (word in listOf("ա", "ա000", "ա063", "ա064", "ա127", "ա128", "ա129", "աբգ", "բազ")) {
            assertTrue("expected $word", words.contains(word))
        }
    }

    @Test
    fun `rejects missing words and prefixes`() {
        val words = fixture()
        for (word in listOf("ա130", "ա06", "ա00", "word", "")) {
            assertFalse("unexpected $word", words.contains(word))
        }
    }

    @Test
    fun `handles block boundaries`() {
        val words = fixture()
        assertTrue(words.contains("ա063"))
        assertTrue(words.contains("ա064"))
        assertTrue(words.contains("ա127"))
        assertTrue(words.contains("ա128"))
        assertFalse(words.contains("ա0630"))
    }

    @Test
    fun `lookup is case insensitive`() {
        val words = fixture()
        assertTrue(words.contains("Ա000"))
        assertTrue(words.contains("ԱԲԳ".lowercase(Locale.ROOT)))
    }

    @Test
    fun `empty payload contains nothing`() {
        val empty = ByteArray(16).also {
            "NKP1".toByteArray(Charsets.US_ASCII).copyInto(it)
            // count=0, blockSize=64, blockCount=0
            it[11] = 64
        }
        val words = FrontCodedWords.fromBytes(empty)
        assertFalse(words.contains("ա"))
        assertFalse(words.contains(""))
    }
}
