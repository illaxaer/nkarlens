package dev.nkarlens.translate

import dev.nkarlens.domain.BlockStrategy
import dev.nkarlens.domain.Language
import dev.nkarlens.domain.TranslatedBlock
import dev.nkarlens.ocr.BoundingBox
import dev.nkarlens.ocr.BlockType
import dev.nkarlens.ocr.OcrBlock
import dev.nkarlens.ocr.OcrLine
import dev.nkarlens.text.ArmenianTransliterator
import dev.nkarlens.text.TransliterationTarget
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BlockTranslatorTest {

    private val bbox = BoundingBox(0, 0, 100, 20)

    private class FakeTranslator(
        private val translations: Map<String, String> = emptyMap(),
    ) : Translator {
        override val name: String = "fake"
        var calls: Int = 0
            private set

        override fun preload(source: String, target: String): Boolean = true

        override fun translate(text: String, source: String, target: String): String {
            calls++
            return translations[text] ?: "RU:$text"
        }

        override fun translateLines(
            lines: List<String>,
            source: String,
            target: String,
        ): List<String> = lines.map { translate(it, source, target) }

        override fun close() = Unit
    }

    private class ConstantTranslator(private val output: String) : Translator {
        override val name: String = "constant"
        override fun preload(source: String, target: String): Boolean = true
        override fun translate(text: String, source: String, target: String): String = output
        override fun translateLines(
            lines: List<String>,
            source: String,
            target: String,
        ): List<String> = lines.map { output }

        override fun close() = Unit
    }

    private class ThrowingTranslator : Translator {
        override val name: String = "throwing"
        override fun preload(source: String, target: String): Boolean = true
        override fun translate(text: String, source: String, target: String): String {
            throw IllegalStateException("No position encodings are defined")
        }

        override fun translateLines(
            lines: List<String>,
            source: String,
            target: String,
        ): List<String> = lines.map { translate(it, source, target) }

        override fun close() = Unit
    }

    @Test
    fun parserOnlyDoesNotCallTranslator() {
        val translator = FakeTranslator()
        val block = BlockTranslator(translator).translate(
            0,
            "Ընդհանուր գումարը՝ 12 500 դրամ",
            90,
            bbox,
            Language.RU,
        )
        assertEquals(BlockStrategy.PARSER_ONLY, block.strategy)
        assertEquals(0, translator.calls)
        assertEquals("Общая сумма: 12 500 драм", block.translation)
    }

    @Test
    fun freeTextUsesNmt() {
        val translator = FakeTranslator(
            mapOf("Բարեւ, ինչպես եք:" to "Привет, как вы?"),
        )
        val block = BlockTranslator(translator).translate(
            0,
            "Բարեւ, ինչպես եք։",
            90,
            bbox,
            Language.RU,
        )
        assertEquals(BlockStrategy.NMT_ONLY, block.strategy)
        assertEquals("Привет, как вы?", block.translation)
    }

    @Test
    fun protectedReceiptRestoresNumbers() {
        val block = BlockTranslator(FakeTranslator()).translate(
            0,
            "Կաթ 3.2%, 1 լ — 850 դրամ",
            70,
            bbox,
            Language.RU,
        )
        assertEquals(BlockStrategy.PROTECT_AND_NMT, block.strategy)
        assertTrue(block.translation.contains("850"))
        assertTrue(block.translation.contains("դրամ"))
        assertEquals(BlockTranslator.NOTE_RECEIPT_PARTIAL, block.note)
    }

    @Test
    fun noTranslatorKeepsOriginal() {
        val block = BlockTranslator(null).translate(
            0,
            "Բարեւ",
            90,
            bbox,
            Language.RU,
        )
        assertEquals(BlockStrategy.NO_TRANSLATION, block.strategy)
        assertEquals("Բարեւ", block.translation)
        assertEquals(BlockTranslator.NOTE_TRANSLATION_UNAVAILABLE, block.note)
    }

    @Test
    fun translatorFailureShowsFailureNote() {
        val block = BlockTranslator(ThrowingTranslator()).translate(
            0,
            "Բարեւ",
            90,
            bbox,
            Language.RU,
        )
        assertEquals(BlockStrategy.NO_TRANSLATION, block.strategy)
        assertEquals("Բարեւ", block.translation)
        assertEquals(BlockTranslator.NOTE_TRANSLATION_FAILED, block.note)
    }

    @Test
    fun parserOnlyWorksWithoutTranslator() {
        val block = BlockTranslator(null).translate(
            0,
            "Ընդհանուր գումարը՝ 12 500 դրամ",
            90,
            bbox,
            Language.RU,
        )
        assertEquals(BlockStrategy.PARSER_ONLY, block.strategy)
        assertEquals("Общая сумма: 12 500 драм", block.translation)
    }

    @Test
    fun emptyTextIsNotTranslated() {
        val block = BlockTranslator(FakeTranslator()).translate(
            0,
            "   ",
            90,
            bbox,
            Language.RU,
        )
        assertEquals(BlockStrategy.NO_TRANSLATION, block.strategy)
        assertEquals("", block.translation)
        assertEquals(BlockTranslator.NOTE_EMPTY, block.note)
    }

    @Test
    fun cacheAvoidsSecondTranslation() {
        val translator = FakeTranslator()
        val blockTranslator = BlockTranslator(translator)
        blockTranslator.translate(0, "Բարեւ", 90, bbox, Language.RU)
        blockTranslator.translate(1, "Բարեւ", 90, bbox, Language.RU)
        assertEquals(1, translator.calls)
    }

    @Test
    fun restoreFailureShowsBothVersions() {
        val block = BlockTranslator(ConstantTranslator("перевод без чисел")).translate(
            0,
            "Կաթ 3.2%, 1 լ — 850 դրամ",
            70,
            bbox,
            Language.RU,
        )
        assertEquals(BlockStrategy.PROTECT_AND_NMT, block.strategy)
        assertEquals(BlockTranslator.NOTE_RESTORE_FAILED, block.note)
        assertTrue(block.translation.contains("---"))
    }

    @Test
    fun englishTargetIsLocalized() {
        val block = BlockTranslator(FakeTranslator()).translate(
            0,
            "Ընդհանուր գումարը՝ 12 500 դրամ",
            90,
            bbox,
            Language.EN,
        )
        assertEquals("Total: 12 500 drams", block.translation)
    }

    @Test
    fun receiptContextProtectsAmount() {
        val block = BlockTranslator(FakeTranslator()).translate(
            0,
            "12 500 դրամ",
            90,
            bbox,
            Language.RU,
            receiptContext = true,
        )
        assertEquals(BlockStrategy.PROTECT_AND_NMT, block.strategy)
        assertTrue(block.translation.contains("12 500"))
    }

    @Test
    fun properNounBlockIsTransliteratedWithoutNmt() {
        val translator = FakeTranslator()
        val block = BlockTranslator(translator).translate(
            0,
            "Ես Գագիկի հետ եմ",
            90,
            bbox,
            Language.RU,
            isProperNoun = true,
        )
        assertEquals(BlockStrategy.TRANSLITERATED, block.strategy)
        assertEquals(
            ArmenianTransliterator.transliterate("Ես Գագիկի հետ եմ", TransliterationTarget.ISO_9985),
            block.translation,
        )
        assertTrue(block.isProperNoun)
        assertEquals(0, translator.calls)
    }

    @Test
    fun mixedBatchOnlyPlainGoesToNmt() {
        val translator = FakeTranslator()
        val blockTranslator = BlockTranslator(translator)
        val proper = blockTranslator.translate(
            0,
            "Ես Գագիկի հետ եմ",
            90,
            bbox,
            Language.RU,
            isProperNoun = true,
        )
        val plain = blockTranslator.translate(1, "Բարեւ", 90, bbox, Language.RU)
        assertEquals(BlockStrategy.TRANSLITERATED, proper.strategy)
        assertEquals(BlockStrategy.NMT_ONLY, plain.strategy)
        assertFalse(plain.isProperNoun)
        assertEquals(1, translator.calls)
    }

    @Test
    fun englishBlockIsShownWithoutNmt() {
        val translator = FakeTranslator()
        val blockTranslator = BlockTranslator(translator)
        val block = blockTranslator.translate(
            0,
            "Thank you for your visit",
            90,
            bbox,
            Language.RU,
        )
        assertEquals(BlockStrategy.PASS_THROUGH, block.strategy)
        assertEquals("Thank you for your visit", block.translation)
        assertEquals(0, translator.calls)
    }

    @Test
    fun latinReceiptLineIsShownWithoutNmt() {
        val translator = FakeTranslator()
        val blockTranslator = BlockTranslator(translator)
        val block = blockTranslator.translate(0, "SAS KOMITAS 1250 AMD", 80, bbox, Language.RU)
        assertEquals(BlockStrategy.PASS_THROUGH, block.strategy)
        assertEquals("SAS KOMITAS 1250 AMD", block.translation)
        assertEquals(0, translator.calls)
    }

    @Test
    fun armenianBlockWithLatinDigitsIsStillTranslated() {
        val translator = FakeTranslator()
        val blockTranslator = BlockTranslator(translator)
        val block = blockTranslator.translate(0, "Գինը 1250 AMD է", 80, bbox, Language.RU)
        assertTrue(block.strategy != BlockStrategy.PASS_THROUGH)
        assertEquals(1, translator.calls)
    }

    @Test
    fun newFieldsDefaultToFalse() {
        val block = OcrBlock.fromLines(listOf(OcrLine("Տեքստ", 90, bbox)), BlockType.LINE)
        assertFalse(block.isProperNoun)
        val translated = TranslatedBlock(
            id = 0,
            originalText = "Տեքստ",
            translation = "Текст",
            confidence = 90,
            bbox = bbox,
            strategy = BlockStrategy.NMT_ONLY,
        )
        assertFalse(translated.isProperNoun)
    }
}
