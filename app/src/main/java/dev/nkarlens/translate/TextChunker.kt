package dev.nkarlens.translate

/**
 * Splits long OCR blocks into model-sized chunks.
 *
 * Translation model packs have a limited encoder/decoding window. A full page block
 * can easily exceed it, so translation is done per chunk and the results are joined.
 * Splitting prefers sentence boundaries, then whitespace, and only then a hard
 * character split.
 */
internal object TextChunker {
    const val MAX_CHARS = 600

    private val SENTENCE_ENDS = charArrayOf('։', '。', '.', '!', '?', ';', '\n')

    fun chunk(text: String, maxChars: Int = MAX_CHARS): List<String> {
        require(maxChars > 0) { "maxChars must be positive" }

        val trimmed = text.trim()
        if (trimmed.isEmpty()) return emptyList()
        if (trimmed.length <= maxChars) return listOf(trimmed)

        val chunks = mutableListOf<String>()
        var start = 0
        while (start < trimmed.length) {
            val limit = minOf(start + maxChars, trimmed.length)
            if (limit == trimmed.length) {
                trimmed.substring(start).trim()
                    .takeIf { it.isNotEmpty() }
                    ?.let(chunks::add)
                break
            }

            val split = findSplit(trimmed, start, limit)
            trimmed.substring(start, split).trim()
                .takeIf { it.isNotEmpty() }
                ?.let(chunks::add)
            start = split
            while (start < trimmed.length && trimmed[start].isWhitespace()) {
                start++
            }
        }
        return chunks
    }

    private fun findSplit(text: String, start: Int, limit: Int): Int {
        val minSplit = start + (limit - start) / 2

        for (index in limit downTo (minSplit + 1)) {
            if (text[index - 1] in SENTENCE_ENDS) return index
        }
        for (index in limit downTo (minSplit + 1)) {
            if (text[index - 1].isWhitespace()) return index
        }
        return limit
    }
}
