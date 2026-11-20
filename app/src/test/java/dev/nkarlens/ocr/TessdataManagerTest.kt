package dev.nkarlens.ocr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TessdataManagerTest {

    @Test
    fun `copies when model is missing or too small`() {
        assertTrue(TessdataManager.needsCopy(0L, null))
        assertTrue(TessdataManager.needsCopy(999_999L, TessdataManager.MODEL_VERSION))
    }

    @Test
    fun `copies when installed version is missing or outdated`() {
        assertTrue(TessdataManager.needsCopy(3_500_000L, null))
        assertTrue(TessdataManager.needsCopy(3_500_000L, TessdataManager.MODEL_VERSION - 1))
    }

    @Test
    fun `keeps model when size and version match`() {
        assertFalse(TessdataManager.needsCopy(3_500_000L, TessdataManager.MODEL_VERSION))
    }

    @Test
    fun `bundles armenian and english in matching order`() {
        assertEquals(listOf("hye.traineddata", "eng.traineddata"), TessdataManager.MODEL_FILES)
        assertEquals("hye+eng", TessdataManager.OCR_LANGUAGES)
    }
}
