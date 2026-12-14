package dev.nkarlens.lens

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FrameSharpnessTest {
    @Test
    fun uniformImageHasZeroSharpness() {
        val luma = IntArray(32 * 32) { 128 }
        assertEquals(0.0, FrameSharpness.score(luma, 32, 32), 1e-9)
    }

    @Test
    fun stripedImageHasPositiveSharpness() {
        val luma = IntArray(32 * 32) { i -> if ((i / 32) % 2 == 0) 0 else 255 }
        assertTrue(FrameSharpness.score(luma, 32, 32) > 1000.0)
    }

    @Test
    fun flatImageScoresLowerThanStripedImage() {
        val flat = IntArray(64 * 64) { 128 }
        val striped = IntArray(64 * 64) { i -> if ((i / 64) % 2 == 0) 0 else 255 }
        assertTrue(
            FrameSharpness.score(flat, 64, 64) <
                FrameSharpness.score(striped, 64, 64),
        )
    }
}
