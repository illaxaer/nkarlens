package dev.nkarlens.text

/**
 * Replaces protected spans with ASCII placeholders before NMT and restores them afterwards.
 *
 * Placeholders use `[[n]]` because the OPUS-MT tokenizers keep that shape much more reliably
 * than private-use Unicode characters or angle-bracket tokens.
 */
data class ProtectedText(
    val text: String,
    val replacements: List<Pair<String, String>>,
) {
    companion object {

        fun protect(source: String, spans: List<TextSpan>): ProtectedText {
            val merged = mergeSpans(spans)
            if (merged.isEmpty()) return ProtectedText(source, emptyList())

            val replacements = mutableListOf<Pair<String, String>>()
            val builder = StringBuilder(source)
            for ((index, span) in merged.withIndex().reversed()) {
                val original = source.substring(span.start, span.end)
                val placeholder = "[[$index]]"
                replacements.add(0, placeholder to original)
                builder.replace(span.start, span.end, placeholder)
            }
            return ProtectedText(builder.toString(), replacements)
        }

        fun restore(translated: String, replacements: List<Pair<String, String>>): String? {
            if (replacements.isEmpty()) return translated.trim()

            val known = replacements.mapTo(HashSet()) { it.first }
            var result = translated.replace(
                Regex("\\[{1,2}\\s*(\\d+)\\s*]{1,2}"),
            ) {
                val placeholder = "[[${it.groupValues[1]}]]"
                if (placeholder in known) placeholder else it.value
            }
            for ((placeholder, original) in replacements) {
                if (!result.contains(placeholder)) return null
                result = result.replace(placeholder, original)
            }
            return result.replace(Regex("[ \\t]+"), " ").trim()
        }

        private fun mergeSpans(spans: List<TextSpan>): List<TextSpan> {
            if (spans.isEmpty()) return emptyList()
            val sorted = spans.sortedBy { it.start }
            val merged = mutableListOf<TextSpan>()
            for (span in sorted) {
                val last = merged.lastOrNull()
                if (last != null && span.start <= last.end) {
                    merged[merged.lastIndex] = TextSpan(last.start, maxOf(last.end, span.end))
                } else {
                    merged += span
                }
            }
            return merged
        }
    }
}
