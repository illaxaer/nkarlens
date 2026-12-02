package dev.nkarlens.spell

import android.content.res.AssetManager
import java.nio.charset.StandardCharsets
import java.util.Locale

/**
 * Exact, compact membership set for a sorted word list encoded as NKP1.
 *
 * Format: `NKP1`, uint32 count, uint32 blockSize, uint32 blockCount;
 * per block: uint32 absolute offset, uint16 first-word byte length, first
 * word (UTF-8); entries: LEB128 shared byte prefix, LEB128 suffix length,
 * suffix bytes. The first entry of every block has shared = 0.
 */
class FrontCodedWords private constructor(
    private val count: Int,
    private val blockSize: Int,
    private val offsets: IntArray,
    private val firstWords: Array<ByteArray>,
    private val data: ByteArray,
) : ProtectedWords {

    override fun contains(word: String): Boolean {
        if (count == 0) return false
        val target = word.lowercase(Locale.ROOT).toByteArray(StandardCharsets.UTF_8)
        if (target.isEmpty()) return false

        var low = 0
        var high = firstWords.size - 1
        var block = -1
        while (low <= high) {
            val mid = (low + high) ushr 1
            if (compare(firstWords[mid], target) <= 0) {
                block = mid
                low = mid + 1
            } else {
                high = mid - 1
            }
        }
        if (block < 0) return false

        val remaining = minOf(blockSize, count - block * blockSize)
        var cursor = offsets[block]
        var previous = ByteArray(0)
        for (entry in 0 until remaining) {
            val (shared, afterShared) = readVarint(cursor)
            cursor = afterShared
            val (suffixLength, afterLength) = readVarint(cursor)
            cursor = afterLength
            if (suffixLength < 0 || cursor + suffixLength > data.size) {
                throw IllegalArgumentException("corrupt NKP1 entry")
            }
            val suffix = data.copyOfRange(cursor, cursor + suffixLength)
            cursor += suffixLength

            val current = if (entry == 0) {
                require(shared == 0) { "block start must have shared=0" }
                suffix
            } else {
                previous.copyOf(shared) + suffix
            }
            val comparison = compare(current, target)
            if (comparison == 0) return true
            if (comparison > 0) return false
            previous = current
        }
        return false
    }

    private fun readVarint(start: Int): Pair<Int, Int> {
        var result = 0
        var shift = 0
        var position = start
        while (true) {
            require(position < data.size) { "truncated NKP1 varint" }
            val byte = data[position++].toInt() and 0xFF
            result = result or ((byte and 0x7F) shl shift)
            if (byte and 0x80 == 0) return result to position
            shift += 7
            require(shift <= 28) { "NKP1 varint too long" }
        }
    }

    private fun compare(left: ByteArray, right: ByteArray): Int {
        val length = minOf(left.size, right.size)
        for (index in 0 until length) {
            val a = left[index].toInt() and 0xFF
            val b = right[index].toInt() and 0xFF
            if (a != b) return a - b
        }
        return left.size - right.size
    }

    companion object {
        fun fromAsset(assets: AssetManager, path: String): FrontCodedWords =
            assets.open(path).use { it.readBytes() }.let(::fromBytes)

        fun fromBytes(bytes: ByteArray): FrontCodedWords {
            require(bytes.size >= HEADER_SIZE) { "truncated NKP1 header" }
            require(bytes.copyOfRange(0, 4).contentEquals(MAGIC)) { "not an NKP1 payload" }
            val count = readInt(bytes, 4)
            val blockSize = readInt(bytes, 8)
            val blockCount = readInt(bytes, 12)
            require(count >= 0 && blockSize > 0 && blockCount >= 0) { "invalid NKP1 header" }
            require(blockCount == (count + blockSize - 1) / blockSize) { "invalid NKP1 block count" }

            val offsets = IntArray(blockCount)
            val firstWords = Array(blockCount) { ByteArray(0) }
            var position = HEADER_SIZE
            for (block in 0 until blockCount) {
                require(position + 6 <= bytes.size) { "truncated NKP1 index" }
                offsets[block] = readInt(bytes, position)
                val firstLength = readUnsignedShort(bytes, position + 4)
                position += 6
                require(firstLength >= 0 && position + firstLength <= bytes.size) { "truncated NKP1 first word" }
                firstWords[block] = bytes.copyOfRange(position, position + firstLength)
                position += firstLength
                require(offsets[block] in position..bytes.size) { "invalid NKP1 offset" }
            }
            return FrontCodedWords(count, blockSize, offsets, firstWords, bytes)
        }

        private const val HEADER_SIZE = 16
        private val MAGIC = "NKP1".toByteArray(StandardCharsets.US_ASCII)

        private fun readInt(bytes: ByteArray, position: Int): Int =
            ((bytes[position].toInt() and 0xFF) shl 24) or
                ((bytes[position + 1].toInt() and 0xFF) shl 16) or
                ((bytes[position + 2].toInt() and 0xFF) shl 8) or
                (bytes[position + 3].toInt() and 0xFF)

        private fun readUnsignedShort(bytes: ByteArray, position: Int): Int =
            ((bytes[position].toInt() and 0xFF) shl 8) or
                (bytes[position + 1].toInt() and 0xFF)
    }
}
