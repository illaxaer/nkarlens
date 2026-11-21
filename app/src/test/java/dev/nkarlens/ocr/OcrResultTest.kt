package dev.nkarlens.ocr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OcrResultTest {

    @Test
    fun detBoxes_default_isEmpty() {
        val r = OcrResult()
        assertTrue(r.detBoxes.isEmpty())
    }

    @Test
    fun detBoxes_retains_provided_boxes() {
        val boxes = listOf(BoundingBox(1, 2, 3, 4), BoundingBox(10, 20, 30, 40))
        val r = OcrResult(detBoxes = boxes)
        assertEquals(boxes, r.detBoxes)
    }

    @Test
    fun existing_constructors_compile_and_keep_empty_detBoxes() {
        val r = OcrResult(
            lines = emptyList(),
            blocks = emptyList(),
            engineName = "e",
            elapsedMs = 1L,
            imageWidth = 2,
            imageHeight = 3,
        )
        assertTrue(r.detBoxes.isEmpty())
        assertEquals("e", r.engineName)
    }
}
