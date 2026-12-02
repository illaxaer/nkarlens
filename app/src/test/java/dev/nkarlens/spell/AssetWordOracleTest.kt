package dev.nkarlens.spell

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.util.zip.GZIPOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AssetWordOracleTest {

    private val bloomWords = listOf("ըմպելիք", "ծխախոտ", "գազավորված")

    private val oracle: AssetWordOracle by lazy {
        AssetWordOracle(
            bloom = bloomStream(bloomWords),
            freq = gzip("ըմպելիք\t26\nծխախոտ\t92\n"),
            exclude = "# known brands\nարակիր\n".byteInputStream(),
        )
    }

    @Test
    fun `bloom recognises known forms`() {
        assertTrue(oracle.isValid("ըմպելիք"))
        assertTrue(oracle.isValid("ծխախոտ"))
    }

    @Test
    fun `bloom rejects clipped form`() {
        assertFalse(oracle.isValid("մպելիք"))
    }

    @Test
    fun `plain frequency stream is accepted`() {
        val plain = AssetWordOracle(
            bloom = bloomStream(bloomWords),
            freq = ByteArrayInputStream("ըմպելիք\t26\n".toByteArray()),
            exclude = ByteArrayInputStream(ByteArray(0)),
        )
        assertEquals(26, plain.frequency("ըմպելիք"))
    }

    @Test
    fun `exact forms take precedence over bloom false positives`() {
        val bloomOnly = AssetWordOracle(
            bloom = bloomStream(bloomWords + "լավոնական"),
            freq = gzip(""),
            exclude = ByteArrayInputStream(ByteArray(0)),
        )
        assertTrue(bloomOnly.isValid("լավոնական"))

        val exact = object : ProtectedWords {
            override fun contains(word: String): Boolean = word == "ըմպելիք"
        }
        val withExact = AssetWordOracle(
            bloom = bloomStream(bloomWords + "լավոնական"),
            freq = gzip(""),
            exclude = ByteArrayInputStream(ByteArray(0)),
            exactWords = exact,
        )
        assertTrue(withExact.isValid("ըմպելիք"))
        assertFalse(withExact.isValid("լավոնական"))
    }

    @Test
    fun `frequency returns tetrak count`() {
        assertEquals(26, oracle.frequency("ըմպելիք"))
        assertEquals(0, oracle.frequency("անհայտ"))
    }

    @Test
    fun `exclude tokens are loaded`() {
        assertTrue(oracle.isExcluded("արակիր"))
        assertFalse(oracle.isExcluded("ըմպելիք"))
    }

    private fun bloomStream(words: List<String>): InputStream {
        val n = words.size
        val mBits = maxOf(1024, ((n * 10 + 7) / 8) * 8)
        val bits = ByteArray(mBits / 8)
        for (word in words) {
            val h1 = fnv1a64(word.toByteArray(Charsets.UTF_8))
            val h2 = h1 * SPLITMIX
            for (i in 0 until K) {
                val index = (((h1 + i * h2) and 0x7FFFFFFFFFFFFFFFL) % mBits).toInt()
                bits[index ushr 3] = (bits[index ushr 3].toInt() or (1 shl (index and 7))).toByte()
            }
        }
        val out = ByteArrayOutputStream()
        out.write("NKB1".toByteArray(Charsets.US_ASCII))
        out.write(intBytes(mBits))
        out.write(intBytes(K))
        out.write(bits)
        return ByteArrayInputStream(out.toByteArray())
    }

    private fun intBytes(value: Int): ByteArray = byteArrayOf(
        (value ushr 24).toByte(),
        (value ushr 16).toByte(),
        (value ushr 8).toByte(),
        value.toByte(),
    )

    private fun fnv1a64(bytes: ByteArray): Long {
        var h = FNV_OFFSET
        for (b in bytes) {
            h = h xor (b.toLong() and 0xFF)
            h *= FNV_PRIME
        }
        return h
    }

    private fun gzip(text: String): InputStream {
        val out = ByteArrayOutputStream()
        GZIPOutputStream(out).use { it.write(text.toByteArray(Charsets.UTF_8)) }
        return ByteArrayInputStream(out.toByteArray())
    }

    private companion object {
        const val K = 7
        const val FNV_OFFSET = -3750763034362895579L
        const val FNV_PRIME = 1099511628211L
        const val SPLITMIX = -7046029254386353131L
    }
}
