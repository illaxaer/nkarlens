package dev.nkarlens.lens

import dev.nkarlens.domain.BlockStrategy
import dev.nkarlens.domain.LensOverlayItem
import dev.nkarlens.ocr.BoundingBox
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LensTapPolicyTest {

    private fun item(id: Int = 1, translated: String = "") = LensOverlayItem(
        id = id,
        bbox = BoundingBox(0, 0, 10, 10),
        words = emptyList(),
        originalText = "Բարև",
        translatedText = translated,
        strategy = BlockStrategy.NMT_ONLY,
        isProperNoun = false,
    )

    @Test
    fun untranslatedBlockStartsTranslation() {
        assertTrue(shouldTranslateLens(item(), emptySet()))
    }

    @Test
    fun alreadyTranslatedBlockDoesNotRestart() {
        assertFalse(shouldTranslateLens(item(translated = "Привет"), emptySet()))
    }

    @Test
    fun translatingBlockDoesNotStartAgain() {
        assertFalse(shouldTranslateLens(item(), setOf(1)))
    }
}
