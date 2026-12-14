package dev.nkarlens.lens

import org.junit.Assert.assertEquals
import org.junit.Test

class LiveFrameGeometryTest {
    @Test
    fun wideImageCropsWidth() {
        val r = centerCropRect(4000, 3000, 3, 4)
        assertEquals(875, r.left)
        assertEquals(0, r.top)
        assertEquals(2250, r.width)
        assertEquals(3000, r.height)
    }

    @Test
    fun tallImageCropsHeight() {
        val r = centerCropRect(3000, 5000, 3, 4)
        assertEquals(0, r.left)
        assertEquals(500, r.top)
        assertEquals(3000, r.width)
        assertEquals(4000, r.height)
    }

    @Test
    fun exactAspectIsNotCropped() {
        val r = centerCropRect(3000, 4000, 3, 4)
        assertEquals(0, r.left)
        assertEquals(0, r.top)
        assertEquals(3000, r.width)
        assertEquals(4000, r.height)
    }
}
