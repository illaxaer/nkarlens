package dev.nkarlens.spell

import android.content.Context
import java.io.BufferedReader
import java.io.ByteArrayInputStream
import java.io.FileNotFoundException
import java.io.InputStream
import java.io.InputStreamReader
import java.util.Locale
import java.util.zip.GZIPInputStream

/**
 * [WordOracle] backed by the generated assets:
 * a Bloom filter of valid forms, Tetrak frequencies, and the exclusion list.
 */
class AssetWordOracle(
    bloom: InputStream,
    freq: InputStream,
    exclude: InputStream,
    private val protectedWords: ProtectedWords? = null,
    private val exactWords: ProtectedWords? = null,
) : WordOracle, ProtectedWords {

    private val bits: ByteArray
    private val mBits: Int
    private val k: Int
    private val frequencies: Map<String, Int>
    val excluded: Set<String>

    init {
        val header = ByteArray(HEADER_BYTES)
        var read = 0
        while (read < header.size) {
            val n = bloom.read(header, read, header.size - read)
            if (n < 0) error("truncated spell Bloom header")
            read += n
        }
        require(String(header, 0, 4, Charsets.US_ASCII) == MAGIC) {
            "unexpected spell Bloom magic"
        }
        mBits = readInt(header, 4)
        k = readInt(header, 8)
        require(mBits > 0 && mBits % 8 == 0) { "invalid spell Bloom size" }
        require(k in 1..64) { "invalid spell Bloom hash count" }
        bits = bloom.readBytes()
        require(bits.size == mBits / 8) { "truncated spell Bloom bits" }

        frequencies = readFrequencies(freq)
        excluded = readExcluded(exclude)
    }

    override fun isValid(word: String): Boolean {
        val lower = word.lowercase(Locale.ROOT)
        if (lower.isEmpty()) return false
        exactWords?.let { return it.contains(lower) }
        val h1 = fnv1a64(lower)
        val h2 = h1 * SPLITMIX
        for (i in 0 until k) {
            val index = (((h1 + i * h2) and 0x7FFFFFFFFFFFFFFFL) % mBits).toInt()
            if (bits[index ushr 3].toInt() and (1 shl (index and 7)) == 0) return false
        }
        return true
    }

    override fun frequency(word: String): Int =
        frequencies[word.lowercase(Locale.ROOT)] ?: 0

    fun isExcluded(word: String): Boolean =
        word.lowercase(Locale.ROOT) in excluded

    override fun contains(word: String): Boolean =
        protectedWords?.contains(word) ?: false

    private fun fnv1a64(value: String): Long {
        var h = FNV_OFFSET
        for (b in value.toByteArray(Charsets.UTF_8)) {
            h = h xor (b.toLong() and 0xFF)
            h *= FNV_PRIME
        }
        return h
    }

    private fun readFrequencies(stream: InputStream): Map<String, Int> {
        val bytes = stream.readBytes()
        val gzipped = bytes.size >= 2 &&
            bytes[0].toInt() and 0xFF == 0x1F &&
            bytes[1].toInt() and 0xFF == 0x8B
        val input = if (gzipped) GZIPInputStream(ByteArrayInputStream(bytes)) else ByteArrayInputStream(bytes)
        return BufferedReader(InputStreamReader(input, Charsets.UTF_8)).useLines { lines ->
            buildMap {
                for (line in lines) {
                    val tab = line.indexOf('\t')
                    if (tab <= 0) continue
                    val count = line.substring(tab + 1).toIntOrNull() ?: continue
                    put(line.substring(0, tab).lowercase(Locale.ROOT), count)
                }
            }
        }
    }

    private fun readExcluded(stream: InputStream): Set<String> =
        BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).useLines { lines ->
            lines.map { it.trim() }
                .filter { it.isNotEmpty() && !it.startsWith("#") }
                .map { it.lowercase(Locale.ROOT) }
                .toSet()
        }

    companion object {
        private const val MAGIC = "NKB1"
        private const val HEADER_BYTES = 12
        private const val FNV_OFFSET = -3750763034362895579L
        private const val FNV_PRIME = 1099511628211L
        private const val SPLITMIX = -7046029254386353131L

        fun fromAssets(context: Context): AssetWordOracle {
            val assets = context.assets
            val protectedWords = CompositeProtectedWords.fromAssets(
                assets,
                listOf(
                    "spell/protected_edge.bin",
                    "spell/protected_homoglyph.bin",
                    "spell/protected_service.bin",
                    "spell/protected_brands.bin",
                    "spell/protected_names.bin",
                ),
            )
            // AAPT2 transparently unpacks assets ending in .gz and drops the
            // suffix, so the packaged file is spell/freq.tsv; keep the .gz
            // fallback for other packaging paths.
            val freqStream = try {
                assets.open("spell/freq.tsv")
            } catch (_: FileNotFoundException) {
                assets.open("spell/freq.tsv.gz")
            }
            val exactWords = runCatching {
                FrontCodedWords.fromAsset(assets, "spell/forms.bin")
            }.getOrNull()
            return assets.open("spell/forms.bloom").use { bloom ->
                freqStream.use { freq ->
                    assets.open("spell/exclude.txt").use { exclude ->
                        AssetWordOracle(bloom, freq, exclude, protectedWords, exactWords)
                    }
                }
            }
        }

        private fun readInt(bytes: ByteArray, offset: Int): Int =
            ((bytes[offset].toInt() and 0xFF) shl 24) or
                ((bytes[offset + 1].toInt() and 0xFF) shl 16) or
                ((bytes[offset + 2].toInt() and 0xFF) shl 8) or
                (bytes[offset + 3].toInt() and 0xFF)
    }
}
