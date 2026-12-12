package dev.nkarlens.common

import dev.nkarlens.domain.TranslatedBlock

/**
 * One-line, privacy-conscious summary of a translated block for the app log.
 *
 * Full source and translation stay out of the log; previews are flattened to a
 * single line and capped so a 22-line receipt block cannot flood the file.
 */
object BlockLogFormatter {

    private const val PREVIEW_LIMIT = 60
    private val horizontalWhitespace = Regex("[ \\t]+")

    fun format(block: TranslatedBlock, sentences: Int): String = buildString {
        append("block ").append(block.id)
        append(" sentences=").append(sentences)
        append(" strategy=").append(block.strategy.name)
        append(" beam=").append(block.beamUsed)
        append(" corrections=").append(block.correctionCount)
        append(" confidence=").append(block.confidence)
        append(" note=")
        if (block.note == null) {
            append('-')
        } else {
            append('"').append(preview(block.note)).append('"')
        }
        append(" src=\"").append(preview(block.originalText)).append('"')
        append(" dst=\"").append(preview(block.translation)).append('"')
    }

    private fun preview(text: String): String {
        val flattened = text
            .replace("\r\n", "\n")
            .replace('\r', '\n')
            .replace("\n", "|")
            .replace('"', '\'')
            .replace(horizontalWhitespace, " ")
            .trim()
        return if (flattened.length <= PREVIEW_LIMIT) {
            flattened
        } else {
            flattened.take(PREVIEW_LIMIT) + "…"
        }
    }
}
