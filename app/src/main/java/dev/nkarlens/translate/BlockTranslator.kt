package dev.nkarlens.translate

import dev.nkarlens.domain.BlockStrategy
import dev.nkarlens.domain.Language
import dev.nkarlens.domain.TranslatedBlock
import dev.nkarlens.ocr.BoundingBox
import dev.nkarlens.text.ArmenianTransliterator
import dev.nkarlens.text.ParseStrategy
import dev.nkarlens.text.ProtectedText
import dev.nkarlens.text.ReceiptParser
import dev.nkarlens.text.ReceiptRenderer
import dev.nkarlens.text.SentenceSplitter
import dev.nkarlens.text.TextNormalizer
import dev.nkarlens.text.TransliterationTarget

/**
 * Turns one OCR block into a translated block.
 *
 * Strategy:
 * 1. proper-noun block -> ISO 9985 transliteration without NMT;
 * 2. fully parsed receipt field -> render without NMT;
 * 3. partial receipt/item -> protect numbers/dates/phones/currency, NMT the rest, restore;
 * 4. free text -> NMT;
 * 5. no translator -> keep the original and explain why.
 */
class BlockTranslator(
    private val translator: Translator?,
    private val cache: TranslationCache = TranslationCache(),
    private val parser: ReceiptParser = ReceiptParser(),
) {

    private data class Outcome(
        val text: String,
        val strategy: BlockStrategy,
        val note: String? = null,
    )

    fun translate(
        id: Int,
        text: String,
        confidence: Int,
        bbox: BoundingBox,
        target: Language,
        receiptContext: Boolean = false,
        isProperNoun: Boolean = false,
        onProgress: ((String) -> Unit)? = null,
    ): TranslatedBlock {
        val normalized = TextNormalizer.normalize(text)
        if (normalized.isBlank()) {
            return TranslatedBlock(
                id = id,
                originalText = text,
                translation = "",
                confidence = confidence,
                bbox = bbox,
                strategy = BlockStrategy.NO_TRANSLATION,
                note = NOTE_EMPTY,
            )
        }

        if (isLatinOnly(normalized)) {
            return TranslatedBlock(
                id = id,
                originalText = normalized,
                translation = TextNormalizer.toSingleLine(normalized),
                confidence = confidence,
                bbox = bbox,
                strategy = BlockStrategy.PASS_THROUGH,
            )
        }

        if (isProperNoun) {
            return TranslatedBlock(
                id = id,
                originalText = normalized,
                translation = ArmenianTransliterator.transliterate(
                    normalized,
                    TransliterationTarget.ISO_9985,
                ),
                confidence = confidence,
                bbox = bbox,
                strategy = BlockStrategy.TRANSLITERATED,
                isProperNoun = true,
            )
        }

        val parse = parser.parse(normalized, receiptContext)
        val chunks = SentenceSplitter.split(normalized).ifEmpty { listOf(normalized) }
        val outcome = when (parse.strategy) {
            ParseStrategy.PARSER_ONLY -> Outcome(
                text = ReceiptRenderer.render(parse, target),
                strategy = BlockStrategy.PARSER_ONLY,
            )

            ParseStrategy.PROTECT_AND_NMT -> translateProtected(chunks, target, onProgress)
            ParseStrategy.NMT_ONLY -> translatePlain(chunks, target, onProgress)
        }

        val note = outcome.note ?: if (
            parse.fields.isNotEmpty() && outcome.strategy != BlockStrategy.PARSER_ONLY
        ) {
            NOTE_RECEIPT_PARTIAL
        } else {
            null
        }

        return TranslatedBlock(
            id = id,
            originalText = normalized,
            translation = outcome.text,
            confidence = confidence,
            bbox = bbox,
            strategy = outcome.strategy,
            note = note,
            isProperNoun = isProperNoun,
        )
    }

    private fun translateProtected(
        chunks: List<String>,
        target: Language,
        onProgress: ((String) -> Unit)?,
    ): Outcome {
        val translated = mutableListOf<String>()
        var restoreFailed = false
        for (chunk in chunks) {
            val singleLine = TextNormalizer.toSingleLine(chunk)
            val protected = ProtectedText.protect(singleLine, parser.findProtectedSpans(singleLine))
            val nmt = when (val result = translateCached(protected.text, target)) {
                is TranslationResult.Success -> result.text
                TranslationResult.Unavailable -> return Outcome(
                    singleLine,
                    BlockStrategy.NO_TRANSLATION,
                    NOTE_TRANSLATION_UNAVAILABLE,
                )
                TranslationResult.Failed -> return Outcome(
                    singleLine,
                    BlockStrategy.NO_TRANSLATION,
                    NOTE_TRANSLATION_FAILED,
                )
            }

            val restored = ProtectedText.restore(nmt, protected.replacements)
            if (restored != null) {
                translated += restored
            } else {
                translated += "$singleLine\n---\n$nmt"
                restoreFailed = true
            }
            onProgress?.invoke(translated.joinToString(" "))
        }
        return Outcome(
            text = translated.joinToString(" "),
            strategy = BlockStrategy.PROTECT_AND_NMT,
            note = if (restoreFailed) NOTE_RESTORE_FAILED else null,
        )
    }

    private fun translatePlain(
        chunks: List<String>,
        target: Language,
        onProgress: ((String) -> Unit)?,
    ): Outcome {
        val translated = mutableListOf<String>()
        for (chunk in chunks) {
            val singleLine = TextNormalizer.toSingleLine(chunk)
            when (val result = translateCached(singleLine, target)) {
                is TranslationResult.Success -> translated += result.text
                TranslationResult.Unavailable -> return Outcome(
                    singleLine,
                    BlockStrategy.NO_TRANSLATION,
                    NOTE_TRANSLATION_UNAVAILABLE,
                )
                TranslationResult.Failed -> return Outcome(
                    singleLine,
                    BlockStrategy.NO_TRANSLATION,
                    NOTE_TRANSLATION_FAILED,
                )
            }
            onProgress?.invoke(translated.joinToString(" "))
        }
        return Outcome(translated.joinToString(" "), BlockStrategy.NMT_ONLY)
    }

    /**
     * True when the block has Latin letters and no Armenian letters. Such text is already in
     * the target alphabet, so it is shown as-is instead of being fed to the Armenian model.
     */
    private fun isLatinOnly(text: String): Boolean {
        // Latin letters and digits count, but isolated single characters are ignored so
        // an Armenian word carrying one stray Latin-looking glyph is not swallowed.
        var latinOrDigit = 0
        for (ch in text) {
            if (ch in ARMENIAN_LETTERS) return false
            if (ch.isLatinLetter() || ch.isDigit()) latinOrDigit++
        }
        return latinOrDigit >= 2
    }

    private fun Char.isLatinLetter(): Boolean =
        isLetter() && code in LATIN_LETTER_START..LATIN_LETTER_END

    private fun translateCached(text: String, target: Language): TranslationResult {
        cache.get(text, target)?.let { return TranslationResult.Success(it) }
        val active = translator ?: return TranslationResult.Unavailable
        return try {
            val translated = active.translate(sentenceCaseForNmt(text), "hy", target.code)
            cache.put(text, target, translated)
            TranslationResult.Success(translated)
        } catch (e: Exception) {
            TranslationResult.Failed
        }
    }

    private sealed class TranslationResult {
        data class Success(val text: String) : TranslationResult()
        object Unavailable : TranslationResult()
        object Failed : TranslationResult()
    }

    companion object {
        const val NOTE_EMPTY = "Текст не распознан."
        const val NOTE_RECEIPT_PARTIAL = "Поля чека распознаны частично."
        const val NOTE_TRANSLATION_UNAVAILABLE = "Модель перевода не найдена."
        const val NOTE_TRANSLATION_FAILED = "Не удалось перевести текст."
        const val NOTE_RESTORE_FAILED = "Не удалось сохранить числа; показан оригинал и перевод."

        /** Uppercase and lowercase Armenian letters (U+0531..U+0586). */
        private val ARMENIAN_LETTERS = 'Ա'..'ֆ'

        /** Basic Latin plus Latin-1/Extended-A/Extended-B letters. */
        private const val LATIN_LETTER_START = 0x0041
        private const val LATIN_LETTER_END = 0x024F

        private const val CAPS_MIN_LETTERS = 3
        private const val CAPS_MIN_RATIO = 0.70

        /**
         * Both translation models break on all-caps Armenian input, so such text is converted to
         * sentence case before NMT. Anything else is returned unchanged.
         */
        internal fun sentenceCaseForNmt(text: String): String {
            var armenian = 0
            var upper = 0
            for (ch in text) {
                if (ch !in ARMENIAN_LETTERS) continue
                armenian++
                if (ch.isUpperCase()) upper++
            }
            if (armenian < CAPS_MIN_LETTERS || upper.toDouble() / armenian < CAPS_MIN_RATIO) {
                return text
            }
            val lowered = text.lowercase()
            val firstIndex = lowered.indexOfFirst { it in ARMENIAN_LETTERS }
            return lowered.substring(0, firstIndex) +
                lowered[firstIndex].uppercaseChar() +
                lowered.substring(firstIndex + 1)
        }
    }
}
