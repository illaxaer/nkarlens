package dev.nkarlens.translate

import dev.nkarlens.domain.BlockStrategy
import dev.nkarlens.domain.Language
import dev.nkarlens.domain.TranslatedBlock
import dev.nkarlens.ocr.BoundingBox
import dev.nkarlens.text.ParseStrategy
import dev.nkarlens.text.ProtectedText
import dev.nkarlens.text.ReceiptParser
import dev.nkarlens.text.ReceiptRenderer
import dev.nkarlens.text.TextNormalizer

/**
 * Turns one OCR block into a translated block.
 *
 * Strategy:
 * 1. fully parsed receipt field -> render without NMT;
 * 2. partial receipt/item -> protect numbers/dates/phones/currency, NMT the rest, restore;
 * 3. free text -> NMT;
 * 4. no translator -> keep the original and explain why.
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

        val parse = parser.parse(normalized, receiptContext)
        val outcome = when (parse.strategy) {
            ParseStrategy.PARSER_ONLY -> Outcome(
                text = ReceiptRenderer.render(parse, target),
                strategy = BlockStrategy.PARSER_ONLY,
            )

            ParseStrategy.PROTECT_AND_NMT -> translateProtected(normalized, target)
            ParseStrategy.NMT_ONLY -> translatePlain(normalized, target)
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
        )
    }

    private fun translateProtected(text: String, target: Language): Outcome {
        val singleLine = TextNormalizer.toSingleLine(text)
        val protected = ProtectedText.protect(singleLine, parser.findProtectedSpans(singleLine))
        val nmt = translateCached(protected.text, target)
            ?: return Outcome(singleLine, BlockStrategy.NO_TRANSLATION, NOTE_TRANSLATION_UNAVAILABLE)

        val restored = ProtectedText.restore(nmt, protected.replacements)
        return if (restored != null) {
            Outcome(restored, BlockStrategy.PROTECT_AND_NMT)
        } else {
            Outcome(
                text = "$singleLine\n---\n$nmt",
                strategy = BlockStrategy.PROTECT_AND_NMT,
                note = NOTE_RESTORE_FAILED,
            )
        }
    }

    private fun translatePlain(text: String, target: Language): Outcome {
        val singleLine = TextNormalizer.toSingleLine(text)
        val nmt = translateCached(singleLine, target)
            ?: return Outcome(singleLine, BlockStrategy.NO_TRANSLATION, NOTE_TRANSLATION_UNAVAILABLE)
        return Outcome(nmt, BlockStrategy.NMT_ONLY)
    }

    private fun translateCached(text: String, target: Language): String? {
        cache.get(text, target)?.let { return it }
        val active = translator ?: return null
        return try {
            val translated = active.translate(text, "hy", target.code)
            cache.put(text, target, translated)
            translated
        } catch (e: Exception) {
            null
        }
    }

    companion object {
        const val NOTE_EMPTY = "Текст не распознан."
        const val NOTE_RECEIPT_PARTIAL = "Поля чека распознаны частично."
        const val NOTE_TRANSLATION_UNAVAILABLE = "Модель перевода не найдена."
        const val NOTE_RESTORE_FAILED = "Не удалось сохранить числа; показан оригинал и перевод."
    }
}
