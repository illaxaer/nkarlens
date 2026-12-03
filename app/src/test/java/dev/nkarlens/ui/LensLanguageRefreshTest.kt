package dev.nkarlens.ui

import dev.nkarlens.domain.BlockStrategy
import dev.nkarlens.domain.LensOverlayItem
import dev.nkarlens.domain.LensState
import dev.nkarlens.ocr.BoundingBox
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LensLanguageRefreshTest {

    private fun item(id: Int, original: String, translated: String) = LensOverlayItem(
        id = id,
        bbox = BoundingBox(0, 0, 10, 10),
        words = emptyList(),
        originalText = original,
        translatedText = translated,
        strategy = BlockStrategy.NMT_ONLY,
        isProperNoun = false,
    )

    @Test fun selectsOnlyAlreadyTranslatedItems() {
        val state = LensState(
            items = listOf(item(1, "ա", "А"), item(2, "բ", "բ")),
            translatingIds = setOf(3),
        )
        assertEquals(setOf(1), LensLanguageRefresh.translatedIds(state))
    }

    @Test fun resetClearsTextAndBusyForSelectedIds() {
        val state = LensState(
            items = listOf(item(1, "ա", "Старый перевод")),
            translatingIds = setOf(1),
        )
        val reset = LensLanguageRefresh.reset(state, setOf(1))
        assertEquals("ա", reset.items.single().translatedText)
        assertEquals(0, reset.items.single().correctionCount)
        assertTrue(reset.translatingIds.isEmpty())
    }

    @Test fun resetLeavesUntouchedItemsAlone() {
        val state = LensState(items = listOf(item(1, "ա", "А"), item(2, "բ", "Б")))
        val reset = LensLanguageRefresh.reset(state, setOf(1))
        assertEquals("ա", reset.items[0].translatedText)
        assertEquals("Б", reset.items[1].translatedText)
    }
}
