package dev.nkarlens.ui

import dev.nkarlens.domain.BlockStrategy
import dev.nkarlens.domain.Language
import dev.nkarlens.domain.TranslatedBlock
import dev.nkarlens.domain.UiState
import dev.nkarlens.ocr.BoundingBox
import dev.nkarlens.text.TransliterationTarget
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BlockPresentationTest {

    private fun block(
        id: Int = 1,
        original: String = "Գագիկ",
        translation: String = "Гагик",
    ) = TranslatedBlock(
        id = id,
        originalText = original,
        translation = translation,
        confidence = 90,
        bbox = BoundingBox(0, 0, 10, 10),
        strategy = BlockStrategy.NMT_ONLY,
    )

    @Test
    fun translatedBlockHasExtraActions() {
        val b = block(translation = "Текст")
        assertEquals(
            listOf(
                BlockMenuAction.EDIT,
                BlockMenuAction.COPY,
                BlockMenuAction.TRANSLITERATE,
                BlockMenuAction.DELETE,
            ),
            blockMenuActions(b),
        )
    }

    @Test
    fun ruAlsoOffersTransliteration() {
        val b = block(translation = "Текст")
        assertEquals(
            listOf(
                BlockMenuAction.EDIT,
                BlockMenuAction.COPY,
                BlockMenuAction.TRANSLITERATE,
                BlockMenuAction.DELETE,
            ),
            blockMenuActions(b, Language.RU),
        )
    }

    @Test
    fun emptyTranslationHasOnlyEditAndCopy() {
        val b = block(translation = "")
        assertEquals(listOf(BlockMenuAction.EDIT, BlockMenuAction.COPY), blockMenuActions(b))
    }

    @Test
    fun transliterationReplacesTranslationWhenToggled() {
        val b = block(original = "Գագիկ", translation = "Гагик")
        assertEquals("Гагик", blockDisplayText(b, false, TransliterationTarget.LATIN_READABLE))
        assertEquals("Gagik", blockDisplayText(b, true, TransliterationTarget.LATIN_READABLE))
    }

    @Test
    fun deleteCleansEveryReference() {
        val state = UiState(
            blocks = listOf(block(id = 7), block(id = 8)),
            translatingIds = setOf(7),
            accurateBlockId = 7,
            transliteratedIds = setOf(7),
        )
        val out = state.withBlockDeleted(7)
        assertEquals(listOf(8), out.blocks.map { it.id })
        assertTrue(out.translatingIds.isEmpty())
        assertNull(out.accurateBlockId)
        assertTrue(out.transliteratedIds.isEmpty())
    }

    @Test
    fun toggleAddsAndRemovesId() {
        val on = UiState().withTransliterationToggled(7)
        assertEquals(setOf(7), on.transliteratedIds)
        val off = on.withTransliterationToggled(7)
        assertTrue(off.transliteratedIds.isEmpty())
    }
}
