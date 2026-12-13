package dev.nkarlens.translate

import dev.nkarlens.domain.BlockStrategy
import dev.nkarlens.domain.Language
import dev.nkarlens.domain.TranslatedBlock
import dev.nkarlens.ocr.BoundingBox
import dev.nkarlens.ocr.BlockType
import dev.nkarlens.ocr.OcrBlock
import dev.nkarlens.ocr.OcrLine
import dev.nkarlens.spell.Category
import dev.nkarlens.spell.SafeNormalizer
import dev.nkarlens.spell.WordOracle
import dev.nkarlens.text.ArmenianTransliterator
import dev.nkarlens.text.TransliterationTarget
import dev.nkarlens.text.transliterationTarget
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BlockTranslatorTest {

    private val bbox = BoundingBox(0, 0, 100, 20)

    private val edgeOracle = object : WordOracle {
        override fun isValid(word: String): Boolean = word != "մպելիք"
        override fun frequency(word: String): Int = if (word == "ըմպելիք") 26 else 0
    }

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
        var calls: Int = 0
            private set

        override fun preload(source: String, target: String): Boolean = true
        override fun translate(text: String, source: String, target: String): String {
            calls++
            return output
        }

        override fun translateLines(
            lines: List<String>,
            source: String,
            target: String,
        ): List<String> = lines.map { translate(it, source, target) }

        override fun close() = Unit
    }

    private class FirstCallDroppingThenThrowingTranslator : Translator {
        override val name: String = "dropping-then-throwing"
        private var calls: Int = 0

        override fun preload(source: String, target: String): Boolean = true

        override fun translate(text: String, source: String, target: String): String {
            if (calls++ == 0) return "Milk"
            throw IllegalStateException("engine unavailable")
        }

        override fun translateLines(
            lines: List<String>,
            source: String,
            target: String,
        ): List<String> = lines.map { translate(it, source, target) }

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
    fun parserOnlyDoesNotCallTranslator() = runBlocking {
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
    fun freeTextUsesNmt() = runBlocking {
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
    fun protectedReceiptRestoresNumbers() = runBlocking {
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
    fun noTranslatorKeepsOriginal() = runBlocking {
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
    fun translatorFailureShowsFailureNote() = runBlocking {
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
    fun parserOnlyWorksWithoutTranslator() = runBlocking {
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
    fun emptyTextIsNotTranslated() = runBlocking {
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
    fun translatesBlockSentenceBySentence() = runBlocking {
        val translator = FakeTranslator()
        val progress = mutableListOf<String>()
        val block = BlockTranslator(translator).translate(
            0,
            "Ա. Բ. Գ.",
            90,
            bbox,
            Language.RU,
            onProgress = { progress += it },
        )
        assertEquals(3, translator.calls)
        assertEquals(3, progress.size)
        assertEquals("RU:Ա. RU:Բ. RU:Գ.", block.translation)
        assertEquals(listOf("RU:Ա.", "RU:Ա. RU:Բ.", "RU:Ա. RU:Բ. RU:Գ."), progress)
    }

    @Test
    fun sameBeamChunksUseOneBatchCall() = runBlocking {
        val translator = BatchRecordingTranslator()
        val block = BlockTranslator(translator).translate(
            0,
            "Ա. Բ. Գ.",
            90,
            bbox,
            Language.RU,
        )
        assertEquals("RU:Ա. RU:Բ. RU:Գ.", block.translation)
        assertEquals(1, translator.batches.size)
        assertEquals(3, translator.batches[0].size)
    }

    @Test
    fun differentBeamsUseSeparateBatchCalls() = runBlocking {
        val translator = BatchRecordingTranslator()
        val lines = listOf(
            BlockTranslator.LineConfidence("Նա գնեց հինգ կիլոգրամ խնձոր:", 95),
            BlockTranslator.LineConfidence("ԱՊԱՐԱՆՔ", 60),
        )
        BlockTranslator(translator, hybridEnabledProvider = { true })
            .translate(
                0,
                "Նա գնեց հինգ կիլոգրամ խնձոր:\nԱՊԱՐԱՆՔ",
                95,
                bbox,
                Language.RU,
                lineConfidences = lines,
            )
        assertEquals(listOf(1, 4), translator.beams)
        assertEquals(2, translator.batches.size)
    }

    @Test
    fun bulletListItemsJoinWithNewline() = runBlocking {
        val translator = FakeTranslator()
        val block = BlockTranslator(translator).translate(
            0,
            "• Առաջին\n• Երկրորդ",
            90,
            bbox,
            Language.RU,
        )
        assertEquals("RU:• Առաջին\nRU:• Երկրորդ", block.translation)
    }

    @Test
    fun multiLineGlossaryLineSkipsNmt() = runBlocking {
        val translator = ConstantTranslator("перевод")
        val block = BlockTranslator(translator).translate(
            0,
            "ԱՐՏԱՐԺՈՒՅԹԻ ԱՌՔ ՈՒ ՎԱՃԱՌՔԻ ՎԵՐԱԲԵՐՅԱԼ ԱՆԴՈՐՐԱԳԻՐ\nժամ:18:38:09",
            90,
            bbox,
            Language.RU,
            receiptContext = true,
        )
        assertEquals(0, translator.calls)
        assertEquals(
            "Квитанция о покупке и продаже валюты Время:18:38:09",
            block.translation,
        )
    }

    @Test
    fun cacheAvoidsSecondTranslation() = runBlocking {
        val translator = FakeTranslator()
        val blockTranslator = BlockTranslator(translator)
        blockTranslator.translate(0, "Բարեւ", 90, bbox, Language.RU)
        blockTranslator.translate(1, "Բարեւ", 90, bbox, Language.RU)
        assertEquals(1, translator.calls)
    }

    @Test
    fun restoreFailureTranslatesTextAroundNumbers() = runBlocking {
        val translator = ConstantTranslator("перевод")
        val block = BlockTranslator(translator).translate(
            0,
            "Կաթ 850000 թարմ",
            70,
            bbox,
            Language.RU,
            receiptContext = true,
        )
        assertEquals(BlockStrategy.PROTECT_AND_NMT, block.strategy)
        assertNotEquals(BlockTranslator.NOTE_RESTORE_FAILED, block.note)
        assertEquals("перевод 850000 перевод", block.translation)
        assertFalse(block.translation.contains("[["))
        assertEquals(3, translator.calls)
    }

    @Test
    fun positionalFallbackFailureKeepsOriginalAndNotes() = runBlocking {
        val translator = FirstCallDroppingThenThrowingTranslator()
        val block = BlockTranslator(translator).translate(
            0,
            "Կաթ 850 դրամ",
            70,
            bbox,
            Language.RU,
        )
        assertEquals(BlockStrategy.PROTECT_AND_NMT, block.strategy)
        assertEquals(BlockTranslator.NOTE_RESTORE_FAILED, block.note)
        assertEquals("Կաթ 850 դրամ", block.translation)
    }

    @Test
    fun numericOnlyChunkIsCopiedWithoutNmt() = runBlocking {
        val translator = FakeTranslator()
        val block = BlockTranslator(translator).translate(
            0,
            "Բարեւ:\n12345",
            90,
            bbox,
            Language.RU,
        )
        assertEquals("RU:Բարեւ:\n12345", block.translation)
        assertEquals(1, translator.calls)
    }

    @Test
    fun numericOnlyChunkInProtectedBlockIsCopiedWithoutNmt() = runBlocking {
        val translator = FakeTranslator()
        val block = BlockTranslator(translator).translate(
            0,
            "Կաթ 850 դրամ։\n12345",
            70,
            bbox,
            Language.RU,
            receiptContext = true,
        )
        assertEquals(BlockStrategy.PROTECT_AND_NMT, block.strategy)
        assertEquals(1, translator.calls)
        assertTrue(block.translation.contains("850"))
        assertTrue(block.translation.contains("12345"))
        assertFalse(block.translation.contains("[["))
    }

    @Test
    fun receiptExactTermUsesGlossaryWithoutNmt() = runBlocking {
        val translator = FakeTranslator()
        val block = BlockTranslator(translator).translate(
            0,
            "Թեյ",
            90,
            bbox,
            Language.EN,
            receiptContext = true,
        )
        assertEquals("tea", block.translation)
        assertEquals(0, translator.calls)
    }

    @Test
    fun exactTermGlossaryIsNotUsedOutsideReceiptContext() = runBlocking {
        val translator = FakeTranslator()
        val block = BlockTranslator(translator).translate(
            0,
            "Թեյ",
            90,
            bbox,
            Language.RU,
        )
        assertEquals("RU:Թեյ", block.translation)
        assertEquals(1, translator.calls)
    }

    @Test
    fun officialHeadingOutsideReceiptContextUsesGlossary() = runBlocking {
        val translator = FakeTranslator()
        val block = BlockTranslator(translator).translate(
            0,
            "ՕՐԻՆԱԿԵԼԻ ՁԵՎ",
            90,
            bbox,
            Language.RU,
        )
        assertEquals("ОБРАЗЕЦ ФОРМЫ", block.translation)
        assertEquals(0, translator.calls)
    }

    @Test
    fun uppercaseTermOutsideReceiptContextUsesGlossary() = runBlocking {
        val translator = FakeTranslator()
        val block = BlockTranslator(translator).translate(
            0,
            "ՀՎԱՀ",
            90,
            bbox,
            Language.RU,
        )
        assertEquals("ИНН", block.translation)
        assertEquals(0, translator.calls)
    }

    private fun ocrLine(text: String, left: Int, top: Int, right: Int, bottom: Int) =
        OcrLine(text, 90, BoundingBox(left, top, right, bottom))

    @Test
    fun receiptTableTranslatesTextCellsAndCopiesNumbers() = runBlocking {
        val translator = FakeTranslator()
        val lines = listOf(
            ocrLine("Քանակ Գին Գումար", 300, 100, 900, 140),
            ocrLine("Սպասարկում 10%", 100, 200, 500, 240),
            ocrLine("100 3235 3235", 600, 200, 1000, 240),
            ocrLine("Տավարի քյաբաբ", 100, 300, 500, 340),
            ocrLine("1,00 2500 2500", 600, 300, 1000, 340),
            ocrLine("Թեյ", 100, 400, 500, 440),
            ocrLine("1,00 1500 1500", 600, 400, 1000, 440),
        )
        val block = BlockTranslator(translator).translate(
            0,
            lines.joinToString("\n") { it.text },
            90,
            bbox,
            Language.EN,
            receiptContext = true,
            lines = lines,
        )
        assertEquals(BlockStrategy.PROTECT_AND_NMT, block.strategy)
        assertTrue(block.translation.contains("Service 10%"))
        assertTrue(block.translation.contains("Beef kebab"))
        assertTrue(block.translation.contains("tea"))
        assertTrue(block.translation.contains("100 3235 3235"))
        assertTrue(block.translation.contains("1,00 2500 2500"))
        assertTrue(block.translation.contains("1,00 1500 1500"))
        assertEquals(0, translator.calls)
        assertFalse(block.translation.contains("[["))
    }

    @Test
    fun mergedRowLineKeepsNumbersOutOfNmt() = runBlocking {
        val translator = FakeTranslator()
        val lines = listOf(
            ocrLine("Քանակ Գին Գումար", 300, 60, 900, 100),
            ocrLine("Սպասարկում 10% 1,00 3235 3235", 100, 140, 1000, 180),
            ocrLine("Տավարի քյաբաբ", 100, 220, 500, 260),
            ocrLine("1,00 2500 2500", 600, 220, 1000, 260),
            ocrLine("Թեյ", 100, 300, 500, 340),
            ocrLine("1,00 1500 1500", 600, 300, 1000, 340),
        )
        val block = BlockTranslator(translator).translate(
            0,
            lines.joinToString("\n") { it.text },
            90,
            bbox,
            Language.EN,
            receiptContext = true,
            lines = lines,
        )
        assertEquals(BlockStrategy.PROTECT_AND_NMT, block.strategy)
        assertTrue(block.translation.contains("Service 10% 1,00 3235 3235"))
        assertTrue(block.translation.contains("Beef kebab 1,00 2500 2500"))
        assertEquals(0, translator.calls)
    }

    @Test
    fun wrappedWordsJoinBeforeNumericSuffix() = runBlocking {
        val translator = FakeTranslator()
        val lines = listOf(
            ocrLine("Քանակ Գին Գումար", 300, 60, 900, 100),
            ocrLine("Տավարի միս թայերեն 1,00 200 2000", 100, 220, 1000, 260),
            ocrLine("ձևով", 110, 250, 220, 280),
            ocrLine("Տավարի քյաբաբ", 100, 300, 500, 340),
            ocrLine("1,00 2500 2500", 600, 300, 1000, 340),
            ocrLine("Թեյ", 100, 380, 500, 420),
            ocrLine("1,00 1500 1500", 600, 380, 1000, 420),
        )
        val block = BlockTranslator(translator).translate(
            0,
            lines.joinToString("\n") { it.text },
            90,
            bbox,
            Language.EN,
            receiptContext = true,
            lines = lines,
        )
        assertEquals(BlockStrategy.PROTECT_AND_NMT, block.strategy)
        assertTrue(
            "wrapped item stays one phrase: ${block.translation}",
            block.translation.contains("Thai-style beef 1,00 200 2000"),
        )
        assertEquals(0, translator.calls)
    }

    @Test
    fun tableCellWithoutGlossaryFallsBackToNmt() = runBlocking {
        val translator = FakeTranslator()
        val lines = listOf(
            ocrLine("Սթեյք զարմանալի", 100, 100, 500, 140),
            ocrLine("1 1000 1000", 600, 100, 1000, 140),
            ocrLine("Տավարի քյաբաբ", 100, 200, 500, 240),
            ocrLine("1 2000 2000", 600, 200, 1000, 240),
            ocrLine("Թեյ", 100, 300, 500, 340),
            ocrLine("1 1500 1500", 600, 300, 1000, 340),
        )
        val block = BlockTranslator(translator).translate(
            0,
            lines.joinToString("\n") { it.text },
            90,
            bbox,
            Language.RU,
            receiptContext = true,
            lines = lines,
        )
        assertEquals(1, translator.calls)
        assertTrue(block.translation.contains("RU:Սթեյք զարմանալի"))
        assertTrue(block.translation.contains("1 1000 1000"))
    }

    @Test
    fun paragraphWithoutNumericCellsUsesSentenceNmt() = runBlocking {
        val translator = FakeTranslator()
        val lines = listOf(
            ocrLine("Առաջին նախադասություն.", 100, 100, 500, 140),
            ocrLine("Երկրորդ նախադասություն.", 100, 200, 500, 240),
            ocrLine("Երրորդ նախադասություն.", 100, 300, 500, 340),
        )
        val block = BlockTranslator(translator).translate(
            0,
            lines.joinToString("\n") { it.text },
            90,
            bbox,
            Language.RU,
            receiptContext = true,
            lines = lines,
        )
        assertTrue(translator.calls > 0)
        assertTrue(block.translation.contains("RU:"))
    }

    @Test
    fun wrappedTableItemJoinsCellsAndKeepsNumbers() = runBlocking {
        val translator = FakeTranslator()
        val lines = listOf(
            ocrLine("Հալապենյոյով և", 166, 968, 556, 1061),
            ocrLine("պանրով կրոկետներ", 161, 1012, 633, 1115),
            ocrLine("1,00 3 235 3 235", 709, 990, 1236, 1084),
            ocrLine("Տավարի քյաբաբ", 161, 1200, 500, 1290),
            ocrLine("1,00 2 500 2 500", 709, 1210, 1236, 1300),
        )
        val block = BlockTranslator(translator).translate(
            0,
            lines.joinToString("\n") { it.text },
            90,
            bbox,
            Language.EN,
            receiptContext = true,
            lines = lines,
        )
        assertTrue(block.translation, block.translation.contains("Jalapeno and cheese croquettes"))
        assertTrue(block.translation, block.translation.contains("1,00 3 235 3 235"))
        assertEquals(0, translator.calls)
    }

    @Test
    fun lowOverlapWrappedTableItemStillJoins() = runBlocking {
        // DSC_0036: вторая строка переноса «ձևով» перекрывает первую всего
        // на 34% высоты (24 px из 71), поэтому порог 0.45 её не склеивал
        // и она уходила отдельной ячейкой «In a way».
        val translator = FakeTranslator()
        val lines = listOf(
            ocrLine("Տավարի միս թայերեն", 178, 1783, 691, 1882),
            ocrLine("ձևով", 184, 1858, 316, 1929),
            ocrLine("1,00 2 000 200", 709, 1816, 1250, 1885),
            ocrLine("Մոխիտո 35 մլ", 200, 2900, 500, 2980),
            ocrLine("2 850 2 850", 709, 2900, 1236, 2980),
            ocrLine("Թեյ", 200, 3438, 313, 3519),
            ocrLine("1 500 1 500", 709, 3450, 1236, 3520),
        )
        val block = BlockTranslator(translator).translate(
            0,
            lines.joinToString("\n") { it.text },
            90,
            bbox,
            Language.EN,
            receiptContext = true,
            lines = lines,
        )
        assertTrue(block.translation, block.translation.contains("Thai-style beef"))
        assertTrue(block.translation, block.translation.contains("1,00 2 000 200"))
        assertFalse(block.translation, block.translation.contains("In a way"))
        assertEquals(0, translator.calls)
    }

    @Test
    fun englishTargetIsLocalized() = runBlocking {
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
    fun receiptContextProtectsAmount() = runBlocking {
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
    fun properNounBlockIsTransliteratedWithoutNmt() = runBlocking {
        val translator = FakeTranslator()
        val block = BlockTranslator(translator).translate(
            0,
            "Ես Գագիկի հետ եմ",
            90,
            bbox,
            Language.EN,
            isProperNoun = true,
        )
        assertEquals(BlockStrategy.TRANSLITERATED, block.strategy)
        assertEquals(
            ArmenianTransliterator.transliterate(
                "Ես Գագիկի հետ եմ",
                Language.EN.transliterationTarget(),
            ),
            block.translation,
        )
        assertTrue(block.isProperNoun)
        assertEquals(0, translator.calls)
    }

    @Test
    fun properNounUsesLatinForBothTargets() = runBlocking {
        val en = BlockTranslator(FakeTranslator()).translate(
            0, "Գագիկ", 90, bbox, Language.EN, isProperNoun = true,
        )
        assertEquals("Gagik", en.translation)
        val ruTranslator = FakeTranslator()
        val ru = BlockTranslator(ruTranslator).translate(
            0, "Գագիկ", 90, bbox, Language.RU, isProperNoun = true,
        )
        assertEquals("Gagik", ru.translation)
        assertEquals(BlockStrategy.TRANSLITERATED, ru.strategy)
        assertEquals(0, ruTranslator.calls)
    }

    @Test
    fun mixedBatchOnlyPlainGoesToNmt() = runBlocking {
        val translator = FakeTranslator()
        val blockTranslator = BlockTranslator(translator)
        val proper = blockTranslator.translate(
            0,
            "Ես Գագիկի հետ եմ",
            90,
            bbox,
            Language.EN,
            isProperNoun = true,
        )
        val plain = blockTranslator.translate(1, "Բարեւ", 90, bbox, Language.RU)
        assertEquals(BlockStrategy.TRANSLITERATED, proper.strategy)
        assertEquals(BlockStrategy.NMT_ONLY, plain.strategy)
        assertFalse(plain.isProperNoun)
        assertEquals(1, translator.calls)
    }

    @Test
    fun englishBlockIsShownWithoutNmt() = runBlocking {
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
    fun latinReceiptLineIsShownWithoutNmt() = runBlocking {
        val translator = FakeTranslator()
        val blockTranslator = BlockTranslator(translator)
        val block = blockTranslator.translate(0, "SAS KOMITAS 1250 AMD", 80, bbox, Language.RU)
        assertEquals(BlockStrategy.PASS_THROUGH, block.strategy)
        assertEquals("SAS KOMITAS 1250 AMD", block.translation)
        assertEquals(0, translator.calls)
    }

    @Test
    fun armenianBlockWithLatinDigitsIsStillTranslated() = runBlocking {
        val translator = FakeTranslator()
        val blockTranslator = BlockTranslator(translator)
        val block = blockTranslator.translate(0, "Գինը 1250 AMD է", 80, bbox, Language.RU)
        assertTrue(block.strategy != BlockStrategy.PASS_THROUGH)
        assertEquals(1, translator.calls)
    }

    @Test
    fun logoWithSingleStrayArmenianLetterIsShownAsIs() = runBlocking {
        val translator = FakeTranslator()
        val blockTranslator = BlockTranslator(translator)
        val block = blockTranslator.translate(
            0,
            "MrеноN2 еevоран\nը\n07 12 2026 181",
            81,
            bbox,
            Language.RU,
        )
        assertEquals(BlockStrategy.PASS_THROUGH, block.strategy)
        assertEquals("MrеноN2 еevоран ը 07 12 2026 181", block.translation)
        assertEquals(0, translator.calls)
    }

    @Test
    fun strayArmenianLineInsideMixedBlockIsCopiedWithoutNmt() = runBlocking {
        val translator = FakeTranslator()
        val block = BlockTranslator(translator).translate(
            0,
            "Գինը 1250 AMD.\nMrеноN2 еevоран",
            85,
            bbox,
            Language.RU,
        )
        assertEquals("RU:Գինը 1250 AMD.\nMrеноN2 еevоран", block.translation)
        assertEquals(1, translator.calls)
    }

    @Test
    fun shortArmenianWordIsStillTranslated() = runBlocking {
        val translator = FakeTranslator()
        val block = BlockTranslator(translator).translate(0, "Ես", 90, bbox, Language.RU)
        assertEquals("RU:Ես", block.translation)
        assertEquals(1, translator.calls)
    }

    private class CapturingTranslator : Translator {
        val inputs = mutableListOf<String>()
        override val name: String = "capturing"
        override fun preload(source: String, target: String): Boolean = true
        override fun translate(text: String, source: String, target: String): String {
            inputs += text
            return "RU"
        }

        override fun translateLines(
            lines: List<String>,
            source: String,
            target: String,
        ): List<String> = lines.map { translate(it, source, target) }

        override fun close() = Unit
    }

    @Test
    fun allCapsBlockIsSentenceCasedForNmt() = runBlocking {
        val translator = CapturingTranslator()
        val original = "ԱՐԱԳ, ՀԱՄԵՂ, ՄԱՏՉԵԼԻ,"
        val block = BlockTranslator(translator).translate(0, original, 90, bbox, Language.RU)
        assertEquals(listOf("Արագ, համեղ, մատչելի,"), translator.inputs)
        assertEquals(original, block.originalText)
    }

    @Test
    fun mixedCaseBlockIsNotChangedForNmt() = runBlocking {
        val translator = CapturingTranslator()
        val original = "ԱՐաԳ, ՀամԵՂ"
        BlockTranslator(translator).translate(0, original, 90, bbox, Language.RU)
        assertEquals(listOf(original), translator.inputs)
    }

    @Test
    fun capsWithPunctuationKeepsPunctuationForNmt() = runBlocking {
        val translator = CapturingTranslator()
        BlockTranslator(translator).translate(0, "ՀԱՄԵՑԵՔ ԼԱՆՉԻ :)", 90, bbox, Language.RU)
        assertEquals(listOf("Համեցեք լանչի :)"), translator.inputs)
    }

    @Test
    fun latinOnlyBlockStaysUntouchedWithoutNmt() = runBlocking {
        val translator = CapturingTranslator()
        val block = BlockTranslator(translator).translate(0, "OKY.AI", 90, bbox, Language.RU)
        assertEquals(BlockStrategy.PASS_THROUGH, block.strategy)
        assertEquals("OKY.AI", block.translation)
        assertEquals(0, translator.inputs.size)
    }

    @Test
    fun shortCapsBlocksFollowLetterThreshold() = runBlocking {
        val translator = CapturingTranslator()
        val blockTranslator = BlockTranslator(translator)
        blockTranslator.translate(0, "ԵՐԵՎԱՆ", 90, bbox, Language.RU)
        blockTranslator.translate(1, "ԲՐԱՎՈ", 90, bbox, Language.RU)
        blockTranslator.translate(2, "ՄԻ", 90, bbox, Language.RU)
        assertEquals(listOf("Երեվան", "Բրավո", "ՄԻ"), translator.inputs)
    }

    @Test
    fun sentenceCaseForNmtAppliesOnlyToAllCapsArmenian() {
        assertEquals("Արագ, համեղ", BlockTranslator.sentenceCaseForNmt("ԱՐԱԳ, ՀԱՄԵՂ"))
        assertEquals("ԱՐաԳ, ՀամԵՂ", BlockTranslator.sentenceCaseForNmt("ԱՐաԳ, ՀամԵՂ"))
        assertEquals("OKY.AI", BlockTranslator.sentenceCaseForNmt("OKY.AI"))
        assertEquals("", BlockTranslator.sentenceCaseForNmt(""))
    }

    @Test
    fun capsCacheKeyIsOriginalText() = runBlocking {
        val translator = CapturingTranslator()
        val blockTranslator = BlockTranslator(translator)
        blockTranslator.translate(0, "ԱՐԱԳ, ՀԱՄԵՂ", 90, bbox, Language.RU)
        val second = blockTranslator.translate(1, "ԱՐԱԳ, ՀԱՄԵՂ", 90, bbox, Language.RU)
        assertEquals(1, translator.inputs.size)
        assertEquals("RU", second.translation)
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

    @Test
    fun selectBeamHybrid() {
        // проза: >=4 слов, >=20 символов, смешанный регистр -> 1
        assertEquals(1, BlockTranslator.selectBeam("Նա գնեց հինգ կիլոգրամ խնձոր", 90))
        assertEquals(2, BlockTranslator.selectBeam("one two", 90))
        assertEquals(4, BlockTranslator.selectBeam("Նա գնեց հինգ կիլոգրամ խնձոր", 80))
        assertEquals(8, BlockTranslator.selectBeam("x", 90, 8))
    }
    @Test
    fun charGuardBlocksShortFourWordChunk() {
        assertEquals(2, BlockTranslator.selectBeam("one two three four", 90)) // 18 символов < 20
    }
    @Test
    fun capsLabelExamplesFromSpikeGetBeam2() {
        assertEquals(2, BlockTranslator.selectBeam("ԿՈՄԻՏԱՍ ՊՈ.. 15 219", 88))       // пример 4 спайка
        assertEquals(2, BlockTranslator.selectBeam("ՆՈՐ ՆՈՐՔ ԹԱՂԱՄԱՍ ԳայԻ 16", 96)) // пример 6 спайка
    }
    @Test
    fun hybridDisabledFallsBackToImplementationDefault() {
        assertEquals(0, BlockTranslator.selectBeam("Նա գնեց հինգ կիլոգրամ խնձոր", 90, hybridEnabled = false))
        assertEquals(8, BlockTranslator.selectBeam("x", 90, override = 8, hybridEnabled = false)) // override wins
    }

    private class BatchRecordingTranslator : Translator {
        val batches = mutableListOf<List<String>>()
        val beams = mutableListOf<Int>()
        override val name = "batch-recording"
        override fun preload(source: String, target: String) = true
        override fun translate(text: String, source: String, target: String): String =
            throw AssertionError("single translate must not be used")
        override fun translate(text: String, source: String, target: String, beamSize: Int): String =
            throw AssertionError("single translate must not be used")
        override fun translateLines(lines: List<String>, source: String, target: String): List<String> =
            throw AssertionError("batch without beam must not be used")
        override fun translateLines(
            lines: List<String>,
            source: String,
            target: String,
            beamSize: Int,
        ): List<String> {
            batches += lines
            beams += beamSize
            return lines.map { "RU:$it" }
        }
        override fun close() {}
    }

    private class RecordingTranslator(private val output: String = "перевод") : Translator {
        val beams = mutableListOf<Int>()
        override val name = "recording"
        override fun preload(source: String, target: String) = true
        override fun translate(text: String, source: String, target: String) = translate(text, source, target, 0)
        override fun translate(text: String, source: String, target: String, beamSize: Int): String {
            beams += beamSize
            return output
        }
        override fun translateLines(lines: List<String>, source: String, target: String) = lines.map { output }
        override fun translateLines(
            lines: List<String>,
            source: String,
            target: String,
            beamSize: Int,
        ): List<String> {
            beams += beamSize
            return lines.map { output }
        }
        override fun close() {}
    }

    @Test
    fun noisyLineInConfidentBlockGetsBeam4() = runBlocking {
        val text = "Նա գնեց հինգ կիլոգրամ խնձոր:\nԱՊԱՐԱՆՔ"
        val lines = listOf(
            BlockTranslator.LineConfidence("Նա գնեց հինգ կիլոգրամ խնձոր:", 95),
            BlockTranslator.LineConfidence("ԱՊԱՐԱՆՔ", 60),
        )
        val t = RecordingTranslator()
        BlockTranslator(t, hybridEnabledProvider = { true })
            .translate(0, text, 95, bbox, Language.RU, lineConfidences = lines)
        assertEquals(listOf(1, 4), t.beams)
    }
    @Test
    fun confidenceForChunkFallsBackWhenNoMatch() {
        assertEquals(95, BlockTranslator.confidenceForChunk("совсем другой текст", listOf(BlockTranslator.LineConfidence("ԱԱՀ", 60)), 95))
    }
    @Test
    fun confidenceForChunkTakesMinOfMatchedLines() {
        val lines = listOf(BlockTranslator.LineConfidence("Նա գնեց", 95), BlockTranslator.LineConfidence("5 կգ", 70))
        assertEquals(70, BlockTranslator.confidenceForChunk("Նա գնեց 5 կգ", lines, 99))
    }

    @Test
    fun cancelBetweenBatchesStopsBeforeNextEngineCall() = runBlocking {
        val firstStarted = CompletableDeferred<Unit>()
        val gate = CompletableDeferred<Unit>()
        val batches = mutableListOf<List<String>>()
        val beams = mutableListOf<Int>()
        val translator = object : Translator {
            override val name = "gated"
            override fun preload(source: String, target: String) = true
            override fun translate(text: String, source: String, target: String): String =
                throw AssertionError("single translate must not be used")
            override fun translate(text: String, source: String, target: String, beamSize: Int): String =
                throw AssertionError("single translate must not be used")
            override fun translateLines(lines: List<String>, source: String, target: String): List<String> =
                throw AssertionError("batch without beam must not be used")
            override fun translateLines(
                lines: List<String>,
                source: String,
                target: String,
                beamSize: Int,
            ): List<String> {
                batches += lines
                beams += beamSize
                if (batches.size == 1) {
                    firstStarted.complete(Unit)
                    runBlocking { gate.await() }
                }
                return lines.map { "перевод" }
            }
            override fun close() {}
        }
        val job = launch(Dispatchers.Default) {
            BlockTranslator(translator, hybridEnabledProvider = { true }).translate(
                0,
                "Առաջին նախադասություն է:\nԵրկրորդ նախադասություն է:",
                95,
                bbox,
                Language.RU,
                lineConfidences = listOf(
                    BlockTranslator.LineConfidence("Առաջին նախադասություն է:", 95),
                    BlockTranslator.LineConfidence("Երկրորդ նախադասություն է:", 60),
                ),
            )
        }
        firstStarted.await()
        job.cancel()
        gate.complete(Unit)
        job.join()
        assertEquals(1, batches.size)
        assertEquals(listOf(2), beams)
    }

    @Test
    fun beamUsedIsMinAcrossChunks() = runBlocking {
        val t = RecordingTranslator()
        val result = BlockTranslator(t, hybridEnabledProvider = { true }).translate(
            0, "Նա գնեց հինգ կիլոգրամ խնձոր:\nԱՊԱՐԱՆՔ", 95, bbox, Language.RU,
            lineConfidences = listOf(
                BlockTranslator.LineConfidence("Նա գնեց հինգ կիլոգրամ խնձոր:", 95),
                BlockTranslator.LineConfidence("ԱՊԱՐԱՆՔ", 60),
            ),
        )
        assertEquals(listOf(1, 4), t.beams)
        assertEquals(1, result.beamUsed)
    }

    @Test
    fun forcedOverrideReachesEngineAndCacheSeparatesBeams() = runBlocking {
        val t = RecordingTranslator()
        val cache = TranslationCache()
        val bt = BlockTranslator(t, cache = cache, beamOverrideProvider = { 4 }, hybridEnabledProvider = { true })
        bt.translate(0, "Նա գնեց հինգ կիլոգրամ խնձոր", 95, bbox, Language.RU)
        assertEquals(listOf(4), t.beams)
        val bt2 = BlockTranslator(t, cache = cache, hybridEnabledProvider = { true })
        bt2.translate(0, "Նա գնեց հինգ կիլոգրամ խնձոր", 95, bbox, Language.RU)
        assertEquals(2, t.beams.size)
    }

    @Test
    fun nonNmtStrategiesHaveBeamUsedZero() = runBlocking {
        val result = BlockTranslator(RecordingTranslator()).translate(0, "Hello World", 95, bbox, Language.RU)
        assertEquals(0, result.beamUsed)
    }

    @Test
    fun normalizerFeedsCorrectedTextToTranslator() = runBlocking {
        val normalizer = SafeNormalizer(edgeOracle, enabled = setOf(Category.EDGE))
        val translator = FakeTranslator(mapOf("ըմպելիք" to "напиток"))
        val block = BlockTranslator(translator, normalizerProvider = { normalizer })
            .translate(1, "մպելիք", 90, bbox, Language.RU)

        assertEquals("մպելիք", block.originalText)
        assertEquals("ըմպելիք", block.correctedText)
        assertEquals(1, block.correctionCount)
        assertEquals("напиток", block.translation)
    }

    @Test
    fun disabledNormalizerLeavesRawText() = runBlocking {
        val block = BlockTranslator(FakeTranslator())
            .translate(1, "մպելիք", 90, bbox, Language.RU)

        assertEquals("մպելիք", block.originalText)
        assertNull(block.correctedText)
        assertEquals(0, block.correctionCount)
    }

    @Test
    fun properNounSkipsNormalizer() = runBlocking {
        val normalizer = SafeNormalizer(edgeOracle, enabled = setOf(Category.EDGE))
        val block = BlockTranslator(FakeTranslator(), normalizerProvider = { normalizer })
            .translate(1, "մպելիք", 90, bbox, Language.EN, isProperNoun = true)

        assertEquals("մպելիք", block.originalText)
        assertNull(block.correctedText)
        assertEquals(0, block.correctionCount)
        assertEquals(BlockStrategy.TRANSLITERATED, block.strategy)
    }
}
