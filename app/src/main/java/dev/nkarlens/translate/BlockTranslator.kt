package dev.nkarlens.translate

import dev.nkarlens.common.AppLog
import dev.nkarlens.domain.ArmenianTextFilter
import dev.nkarlens.domain.BlockStrategy
import dev.nkarlens.domain.Language
import dev.nkarlens.domain.TranslatedBlock
import dev.nkarlens.ocr.BoundingBox
import dev.nkarlens.ocr.OcrLine
import dev.nkarlens.spell.SafeNormalizer
import dev.nkarlens.text.ArmenianCase
import dev.nkarlens.text.ArmenianTransliterator
import dev.nkarlens.text.Glossary
import dev.nkarlens.text.ParseStrategy
import dev.nkarlens.text.ProtectedText
import dev.nkarlens.text.ReceiptParser
import dev.nkarlens.text.ReceiptRenderer
import dev.nkarlens.text.SentenceSplitter
import dev.nkarlens.text.TextNormalizer
import dev.nkarlens.text.TextSpan
import dev.nkarlens.text.supportsTransliteration
import dev.nkarlens.text.transliterationTarget
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/**
 * Turns one OCR block into a translated block.
 *
 * Strategy:
 * 1. proper-noun block -> transliteration in the target script without NMT;
 * 2. fully parsed receipt field -> render without NMT;
 * 3. partial receipt/item -> protect numbers/dates/phones/currency, NMT the rest, restore;
 * 4. free text -> NMT;
 * 5. no translator -> keep the original and explain why.
 */
class BlockTranslator(
    private val translator: Translator?,
    private val cache: TranslationCache = TranslationCache(),
    private val parser: ReceiptParser = ReceiptParser(),
    private val beamOverrideProvider: () -> Int = { 0 },
    private val hybridMinWordsProvider: () -> Int = { 4 },
    private val hybridConfidenceThresholdProvider: () -> Int = { 85 },
    private val hybridEnabledProvider: () -> Boolean = { false },
    private val normalizerProvider: () -> SafeNormalizer? = { null },
) {

    /** OCR confidence of one source line, used to refine beam selection per chunk. */
    data class LineConfidence(val text: String, val confidence: Int)

    private data class Outcome(
        val text: String,
        val strategy: BlockStrategy,
        val note: String? = null,
        val beamUsed: Int = 0,
    )

    suspend fun translate(
        id: Int,
        text: String,
        confidence: Int,
        bbox: BoundingBox,
        target: Language,
        receiptContext: Boolean = false,
        isProperNoun: Boolean = false,
        lineConfidences: List<LineConfidence> = emptyList(),
        lines: List<OcrLine> = emptyList(),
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

        if (normalized.lines().size > 1 &&
            normalized.lines().none { ArmenianTextFilter.hasArmenianWord(it) }
        ) {
            return TranslatedBlock(
                id = id,
                originalText = normalized,
                translation = TextNormalizer.toSingleLine(normalized),
                confidence = confidence,
                bbox = bbox,
                strategy = BlockStrategy.PASS_THROUGH,
            )
        }

        if (isProperNoun && target.supportsTransliteration) {
            return TranslatedBlock(
                id = id,
                originalText = normalized,
                translation = ArmenianTransliterator.transliterate(
                    normalized,
                    target.transliterationTarget(),
                ),
                confidence = confidence,
                bbox = bbox,
                strategy = BlockStrategy.TRANSLITERATED,
                isProperNoun = true,
            )
        }

        val correction = normalizerProvider()?.normalize(normalized)
        val input = correction?.text ?: normalized
        val correctionCount = correction?.corrections?.size ?: 0
        val correctedText = input.takeIf { correctionCount > 0 }
        if (correctionCount > 0) {
            AppLog.i(
                "SPELL",
                "$id: " + correction!!.corrections.joinToString {
                    "${it.original}→${it.corrected} (${it.category})"
                },
            )
        }

        val parse = parser.parse(input, receiptContext)
        val tableOutcome = if (receiptContext && lines.isNotEmpty()) {
            translateTable(lines, target, confidence, lineConfidences, onProgress)
        } else {
            null
        }
        val detailed = SentenceSplitter.splitDetailed(input)
        val chunks = detailed.map { it.text }.ifEmpty { listOf(input) }
        val lineBreaks = if (detailed.isEmpty()) listOf(false) else detailed.map { it.lineBreak }
        val outcome = tableOutcome ?: when (parse.strategy) {
            ParseStrategy.PARSER_ONLY -> Outcome(
                text = ReceiptRenderer.render(parse, target),
                strategy = BlockStrategy.PARSER_ONLY,
            )

            ParseStrategy.PROTECT_AND_NMT -> translateProtected(
                chunks, target, confidence, lineBreaks, lineConfidences, receiptContext, onProgress,
            )
            ParseStrategy.NMT_ONLY -> translatePlain(
                chunks, target, confidence, lineBreaks, lineConfidences, receiptContext, onProgress,
            )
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
            beamUsed = outcome.beamUsed,
            correctionCount = correctionCount,
            correctedText = correctedText,
        )
    }

    private suspend fun translateTable(
        lines: List<OcrLine>,
        target: Language,
        confidence: Int,
        lineConfidences: List<LineConfidence>,
        onProgress: ((String) -> Unit)?,
    ): Outcome? {
        val rows = ReceiptTableLayout.detect(lines) ?: return null
        val translatedRows = mutableListOf<String>()
        var restoreFailed = false
        var minBeam = 0
        val hybridEnabled = hybridEnabledProvider() && target == Language.RU
        for (row in rows) {
            currentCoroutineContext().ensureActive()
            val rendered = mutableListOf<String>()
            for (cell in ReceiptTableLayout.cells(row)) {
                val singleLine = TextNormalizer.toSingleLine(cell.text)
                if (!cell.translatable || !ArmenianTextFilter.isArmenianDominant(singleLine)) {
                    rendered += singleLine
                    continue
                }
                val glossary = Glossary.translateLine(singleLine, target)
                if (glossary != null) {
                    rendered += glossary
                    continue
                }
                val chunkConf = confidenceForChunk(singleLine, lineConfidences, confidence)
                val beam = selectBeam(
                    singleLine,
                    chunkConf,
                    beamOverrideProvider(),
                    hybridMinWordsProvider(),
                    hybridConfidenceThresholdProvider(),
                    hybridEnabled,
                )
                minBeam = if (minBeam == 0) beam else minOf(minBeam, beam)
                val protected = ProtectedText.protect(
                    singleLine,
                    parser.findProtectedSpans(singleLine),
                )
                val nmt = when (val result = translateCached(protected.text, target, beam)) {
                    is TranslationResult.Success -> result.text
                    TranslationResult.Unavailable -> return Outcome(
                        lines.joinToString("\n") { it.text },
                        BlockStrategy.NO_TRANSLATION,
                        NOTE_TRANSLATION_UNAVAILABLE,
                    )
                    TranslationResult.Failed -> return Outcome(
                        lines.joinToString("\n") { it.text },
                        BlockStrategy.NO_TRANSLATION,
                        NOTE_TRANSLATION_FAILED,
                    )
                }
                val restored = ProtectedText.restore(nmt, protected.replacements)
                if (restored != null) {
                    rendered += restored
                } else {
                    rendered += singleLine
                    restoreFailed = true
                }
            }
            translatedRows += rendered.joinToString(" ")
            onProgress?.invoke(translatedRows.joinToString("\n"))
        }
        return Outcome(
            text = translatedRows.joinToString("\n"),
            strategy = BlockStrategy.PROTECT_AND_NMT,
            note = if (restoreFailed) NOTE_RESTORE_FAILED else null,
            beamUsed = minBeam,
        )
    }

    private suspend fun translateProtected(
        chunks: List<String>,
        target: Language,
        confidence: Int,
        lineBreaks: List<Boolean>,
        lineConfidences: List<LineConfidence>,
        receiptContext: Boolean,
        onProgress: ((String) -> Unit)?,
    ): Outcome {
        val plans = planChunks(
            chunks,
            target,
            confidence,
            lineConfidences,
            receiptContext,
            protect = true,
        )
        return executePlans(plans, target, lineBreaks, BlockStrategy.PROTECT_AND_NMT, onProgress)
    }

    private suspend fun translatePlain(
        chunks: List<String>,
        target: Language,
        confidence: Int,
        lineBreaks: List<Boolean>,
        lineConfidences: List<LineConfidence>,
        receiptContext: Boolean,
        onProgress: ((String) -> Unit)?,
    ): Outcome {
        val plans = planChunks(
            chunks,
            target,
            confidence,
            lineConfidences,
            receiptContext,
            protect = false,
        )
        return executePlans(plans, target, lineBreaks, BlockStrategy.NMT_ONLY, onProgress)
    }

    private data class ChunkPlan(
        val chunk: String,
        val singleLine: String,
        val beam: Int,
        val cacheKey: String?,
        val ready: String? = null,
        val protected: ProtectedText? = null,
        val spans: List<TextSpan> = emptyList(),
    )

    /**
     * First phase of translation: no NMT calls, only decisions. Pass-through and glossary
     * chunks are resolved here; everything else is grouped later by beam so one batch call
     * covers all chunks that share the same beam size.
     */
    private suspend fun planChunks(
        chunks: List<String>,
        target: Language,
        confidence: Int,
        lineConfidences: List<LineConfidence>,
        receiptContext: Boolean,
        protect: Boolean,
    ): List<ChunkPlan> {
        val hybridEnabled = hybridEnabledProvider() && target == Language.RU
        val plans = mutableListOf<ChunkPlan>()
        for (chunk in chunks) {
            currentCoroutineContext().ensureActive()
            val singleLine = TextNormalizer.toSingleLine(chunk)
            if (!ArmenianTextFilter.hasArmenian(singleLine)) {
                plans += ChunkPlan(chunk, singleLine, 0, null, ready = singleLine)
                continue
            }
            if (receiptContext || isTerminologyLike(singleLine)) {
                // A block that merged several lines (title + timestamp, label +
                // value) is not an exact term, but may still be fully covered
                // by glossary phrases. Single-word chunks keep exact matching
                // so ordinary sentences always reach NMT.
                val term = if (singleLine.any { it.isWhitespace() }) {
                    Glossary.translateLine(singleLine, target)
                } else {
                    Glossary.translateTerm(singleLine, target)
                }
                if (term != null) {
                    plans += ChunkPlan(chunk, singleLine, 0, null, ready = term)
                    continue
                }
            }
            val chunkConf = confidenceForChunk(chunk, lineConfidences, confidence)
            val beam = selectBeam(
                chunk,
                chunkConf,
                beamOverrideProvider(),
                hybridMinWordsProvider(),
                hybridConfidenceThresholdProvider(),
                hybridEnabled,
            )
            val spans = if (protect) parser.findProtectedSpans(singleLine) else emptyList()
            val protected = if (protect) {
                ProtectedText.protect(singleLine, spans)
            } else {
                null
            }
            val cacheKey = protected?.text ?: singleLine
            plans += ChunkPlan(
                chunk = chunk,
                singleLine = singleLine,
                beam = beam,
                cacheKey = cacheKey,
                ready = cache.get(cacheKey, target, beam),
                protected = protected,
                spans = spans,
            )
        }
        return plans
    }

    /**
     * Second phase: one [Translator.translateLines] call per beam group, then restore
     * placeholders and render chunks in their original order. A batch is a throughput
     * optimization only; each line stays an independent sequence.
     */
    private suspend fun executePlans(
        plans: List<ChunkPlan>,
        target: Language,
        lineBreaks: List<Boolean>,
        strategy: BlockStrategy,
        onProgress: ((String) -> Unit)?,
    ): Outcome {
        val outcomes = arrayOfNulls<String>(plans.size)
        plans.forEachIndexed { index, plan ->
            if (plan.ready != null) outcomes[index] = plan.ready
        }
        val pending = plans.indices
            .filter { plans[it].cacheKey != null && outcomes[it] == null }
            .groupBy { plans[it].beam }
        var restoreFailed = false
        for ((beam, indices) in pending) {
            currentCoroutineContext().ensureActive()
            val active = translator ?: return Outcome(
                plans[indices.first()].singleLine,
                BlockStrategy.NO_TRANSLATION,
                NOTE_TRANSLATION_UNAVAILABLE,
            )
            val inputs = indices.map { sentenceCaseForNmt(plans[it].cacheKey!!) }
            val outputs = try {
                active.translateLines(inputs, "hy", target.code, beam)
            } catch (e: Exception) {
                return Outcome(
                    plans[indices.first()].singleLine,
                    BlockStrategy.NO_TRANSLATION,
                    NOTE_TRANSLATION_FAILED,
                )
            }
            if (outputs.size != indices.size) {
                return Outcome(
                    plans[indices.first()].singleLine,
                    BlockStrategy.NO_TRANSLATION,
                    NOTE_TRANSLATION_FAILED,
                )
            }
            indices.forEachIndexed { position, index ->
                val plan = plans[index]
                val output = outputs[position]
                cache.put(plan.cacheKey!!, target, output, beam)
                val protected = plan.protected
                if (protected == null) {
                    outcomes[index] = output
                } else {
                    val restored = ProtectedText.restore(output, protected.replacements)
                    if (restored != null) {
                        outcomes[index] = restored
                    } else {
                        val positional = restoreBySegments(plan, target)
                        if (positional != null) {
                            outcomes[index] = positional
                        } else {
                            outcomes[index] = plan.singleLine
                            restoreFailed = true
                        }
                    }
                }
            }
        }
        val rendered = mutableListOf<String>()
        val originals = plans.map { it.chunk }
        for (index in plans.indices) {
            rendered += outcomes[index] ?: plans[index].singleLine
            onProgress?.invoke(renderChunks(rendered, originals, lineBreaks))
        }
        return Outcome(
            text = renderChunks(rendered, originals, lineBreaks),
            strategy = strategy,
            note = if (restoreFailed) NOTE_RESTORE_FAILED else null,
            beamUsed = plans.filter { it.cacheKey != null }.minOfOrNull { it.beam } ?: 0,
        )
    }

    /**
     * Positional fallback for a dropped placeholder: translate only the text between
     * protected spans and copy numbers verbatim. Returns null if any segment cannot be
     * translated, so the caller can show the original block instead of a partial mix.
     */
    private suspend fun restoreBySegments(plan: ChunkPlan, target: Language): String? {
        val segments = ProtectedText.segments(plan.singleLine, plan.spans)
        val builder = StringBuilder()
        for (segment in segments) {
            currentCoroutineContext().ensureActive()
            val text = segment.text
            if (segment.isProtected || !ArmenianTextFilter.hasArmenian(text)) {
                builder.append(text)
                continue
            }
            val core = text.trim()
            if (core.isEmpty()) {
                builder.append(text)
                continue
            }
            val leading = text.takeWhile { it.isWhitespace() }
            val trailing = text.takeLastWhile { it.isWhitespace() }
            when (val result = translateCached(core, target, plan.beam)) {
                is TranslationResult.Success -> builder.append(leading).append(result.text).append(trailing)
                TranslationResult.Unavailable, TranslationResult.Failed -> return null
            }
        }
        return builder.toString().replace(Regex("[ \\t]+"), " ").trim()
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

    /**
     * Officialese is usually uppercase or multi-word (`ՀՎԱՀ`, `ՕՐԻՆԱԿԵԼԻ ՁԵՎ`).
     * Receipt context already opts into the glossary; outside receipts we only
     * trust such terminology-shaped chunks, so conversational words like
     * `Բարեւ` still go through NMT.
     */
    private fun isTerminologyLike(text: String): Boolean {
        if (text.any(Char::isWhitespace)) return true
        val letters = text.filter(Char::isLetter)
        return letters.isNotEmpty() && letters.all(Char::isUpperCase)
    }

    private fun translateCached(text: String, target: Language, beam: Int = 0): TranslationResult {
        cache.get(text, target, beam)?.let { return TranslationResult.Success(it) }
        val active = translator ?: return TranslationResult.Unavailable
        return try {
            val translated = active.translate(sentenceCaseForNmt(text), "hy", target.code, beam)
            cache.put(text, target, translated, beam)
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
        private val BULLET_CHARS = setOf('•', '-', '—', '–', '*', '▪', '◦', '‣')

        /**
         * Minimum OCR confidence among source lines matching [chunk]; [fallback] when none match.
         * A noisy line inside an otherwise confident block must still force a robust beam.
         */
        internal fun confidenceForChunk(chunk: String, lines: List<LineConfidence>, fallback: Int): Int {
            val matched = lines.filter {
                it.text.isNotEmpty() && (chunk.contains(it.text) || it.text.contains(chunk))
            }
            return matched.minOfOrNull { it.confidence } ?: fallback
        }

        /** Beam 1 is only for connected prose: at least [MIN_CHARS_FOR_BEAM1] characters. */
        const val MIN_CHARS_FOR_BEAM1 = 20

        /**
         * Hybrid beam selection from the desktop spike, with quality guards:
         * - explicit override (debug/test) wins;
         * - hybrid gate off -> 0 (implementation default, e.g. non-NLLB pack or non-RU target);
         * - low OCR confidence -> beam 4 (noise-robust);
         * - connected sentence (>= minWords, >= [MIN_CHARS_FOR_BEAM1] chars, not an
         *   all-caps label) -> beam 1 (fast, stable on prose);
         * - everything else (short chunk, ALL-CAPS label) -> beam 2.
         */
        fun selectBeam(
            chunk: String,
            confidence: Int,
            override: Int = 0,
            minWords: Int = 4,
            confThreshold: Int = 85,
            hybridEnabled: Boolean = true,
        ): Int {
            if (override > 0) return override.coerceIn(1, 16)
            if (!hybridEnabled) return 0
            if (confidence < confThreshold) return 4
            val words = chunk.trim().split(Regex("\\s+")).count { it.isNotBlank() }
            val prose = words >= minWords &&
                chunk.trim().length >= MIN_CHARS_FOR_BEAM1 &&
                !ArmenianCase.isAllCaps(chunk)
            return if (prose) 1 else 2
        }

        /**
         * Beam used by the manual «Точнее» action — beam4 per user agreement 2026-11-26.
         * beam8 measured 1.89x slower than beam4 on the corpus (1.22x only on 10–15-word
         * phrases) with near-identical quality.
         */
        const val ACCURATE_BEAM = 4

        /** Manual pass for blocks whose fast path already used the engine default beam. */
        const val ACCURATE_BEAM_FALLBACK = 8

        /**
         * Beam for the manual «Точнее» pass. Hybrid RU blocks normally used beam 1–4, so
         * beam4 is a meaningful refinement; blocks without hybrid beam (EN/default) already
         * ran at the engine default beam4, so they need beam8 to speed up.
         */
        fun accurateBeamFor(beamUsed: Int, hybrid: Boolean): Int =
            if (hybrid && beamUsed in 1..ACCURATE_BEAM) ACCURATE_BEAM else ACCURATE_BEAM_FALLBACK

        /**
         * True for chunks that visually start a new line in the OCR block (bullet, digit- or
         * parenthesis-led table/receipt row). Such chunks are joined with a newline rather than
         * a space so the translated block keeps the original row layout.
         */
        fun isLineStartChunk(chunk: String): Boolean {
            val t = chunk.trimStart()
            if (t.isEmpty()) return false
            return t[0] in BULLET_CHARS || t[0].isDigit() || t[0] == '('
        }

        fun renderChunks(
            translated: List<String>,
            originals: List<String>,
            lineBreaks: List<Boolean> = emptyList(),
        ): String {
            val sb = StringBuilder()
            for (i in translated.indices) {
                if (i > 0) {
                    val lineBreak = lineBreaks.getOrElse(i) { false }
                    val sep = if (
                        lineBreak ||
                        isLineStartChunk(originals.getOrElse(i) { "" }) ||
                        isLineStartChunk(originals.getOrElse(i - 1) { "" })
                    ) "\n" else " "
                    sb.append(sep)
                }
                sb.append(translated[i])
            }
            return sb.toString()
        }

        const val NOTE_EMPTY = "Текст не распознан."
        const val NOTE_RECEIPT_PARTIAL = "Поля чека распознаны частично."
        const val NOTE_TRANSLATION_UNAVAILABLE = "Модель перевода не найдена."
        const val NOTE_TRANSLATION_FAILED = "Не удалось перевести текст."
        const val NOTE_RESTORE_FAILED = "Не удалось сохранить числа; показан оригинал."

        /** Uppercase and lowercase Armenian letters (U+0531..U+0586). */
        private val ARMENIAN_LETTERS = 'Ա'..'ֆ'

        /** Basic Latin plus Latin-1/Extended-A/Extended-B letters. */
        private const val LATIN_LETTER_START = 0x0041
        private const val LATIN_LETTER_END = 0x024F

        /**
         * Both translation models break on all-caps Armenian input, so such text is converted to
         * sentence case before NMT. Anything else is returned unchanged.
         */
        internal fun sentenceCaseForNmt(text: String): String {
            if (!ArmenianCase.isAllCaps(text)) return text
            val lowered = text.lowercase()
            val firstIndex = lowered.indexOfFirst { it in ARMENIAN_LETTERS }
            return lowered.substring(0, firstIndex) +
                lowered[firstIndex].uppercaseChar() +
                lowered.substring(firstIndex + 1)
        }
    }
}
