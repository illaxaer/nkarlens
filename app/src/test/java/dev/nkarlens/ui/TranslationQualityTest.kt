package dev.nkarlens.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class TranslationQualityTest {

    @Test
    fun `beam values map to spinner indexes`() {
        assertEquals(0, TranslationQuality.beamIndex(0))
        assertEquals(1, TranslationQuality.beamIndex(1))
        assertEquals(2, TranslationQuality.beamIndex(2))
        assertEquals(3, TranslationQuality.beamIndex(4))
        assertEquals(4, TranslationQuality.beamIndex(8))
    }

    @Test
    fun `unknown beam value falls back to hybrid`() {
        assertEquals(0, TranslationQuality.beamIndex(3))
        assertEquals(0, TranslationQuality.beamIndex(-1))
    }

    @Test
    fun `hybrid values are clamped to usable ranges`() {
        assertEquals(1, TranslationQuality.clampMinWords(0))
        assertEquals(20, TranslationQuality.clampMinWords(99))
        assertEquals(7, TranslationQuality.clampMinWords(7))
        assertEquals(0, TranslationQuality.clampConfidence(-5))
        assertEquals(100, TranslationQuality.clampConfidence(150))
        assertEquals(85, TranslationQuality.clampConfidence(85))
    }
}
