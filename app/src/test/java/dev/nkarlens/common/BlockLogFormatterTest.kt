package dev.nkarlens.common

import dev.nkarlens.domain.BlockStrategy
import dev.nkarlens.domain.TranslatedBlock
import dev.nkarlens.ocr.BoundingBox
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BlockLogFormatterTest {

    private val bbox = BoundingBox(0, 0, 10, 10)

    private fun block(
        id: Int = 7,
        original: String = "Կաթ 850 դրամ",
        translation: String = "Молоко 850 драм",
        strategy: BlockStrategy = BlockStrategy.PROTECT_AND_NMT,
        note: String? = null,
        beam: Int = 0,
        corrections: Int = 0,
        confidence: Int = 91,
    ) = TranslatedBlock(
        id = id,
        originalText = original,
        translation = translation,
        confidence = confidence,
        bbox = bbox,
        strategy = strategy,
        note = note,
        beamUsed = beam,
        correctionCount = corrections,
    )

    @Test
    fun formatsEveryBlockFactOnOneLine() {
        val line = BlockLogFormatter.format(
            block(
                id = 7,
                strategy = BlockStrategy.PROTECT_AND_NMT,
                note = "Поля чека распознаны частично",
                beam = 8,
                corrections = 2,
                confidence = 87,
            ),
            sentences = 3,
        )

        assertEquals(
            "block 7 sentences=3 strategy=PROTECT_AND_NMT beam=8 corrections=2 " +
                "confidence=87 note=\"Поля чека распознаны частично\" " +
                "src=\"Կաթ 850 դրամ\" dst=\"Молоко 850 драм\"",
            line,
        )
    }

    @Test
    fun flattensNewlinesAndNeutralizesQuotesInPreviews() {
        val line = BlockLogFormatter.format(
            block(
                original = "Կաթ\n850 \"դրամ\"",
                translation = "Молоко\r\n850 'драм'",
            ),
            sentences = 1,
        )

        assertFalse("previews must stay on one line: $line", line.contains('\n'))
        assertFalse("previews must stay on one line: $line", line.contains('\r'))
        assertTrue("newlines become pipes: $line", line.contains("Կաթ|850 'դրամ'"))
        assertTrue("newlines become pipes: $line", line.contains("Молоко|850 'драм'"))
        assertTrue("missing note is explicit: $line", line.contains("note=-"))
    }

    @Test
    fun truncatesLongPreviewsToKeepLogLinesBounded() {
        val long = "ա".repeat(200)
        val line = BlockLogFormatter.format(
            block(original = long, translation = long),
            sentences = 1,
        )

        assertTrue("truncation marker expected: $line", line.contains("…"))
        assertTrue("line must stay compact: ${line.length}", line.length < 260)
        assertEquals(
            "each preview is capped at 60 chars",
            2,
            line.split("…").size - 1,
        )
    }
}
