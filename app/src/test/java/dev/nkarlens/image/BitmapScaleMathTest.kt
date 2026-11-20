package dev.nkarlens.image

import org.junit.Assert.assertEquals
import org.junit.Test

class BitmapScaleMathTest {

    @Test
    fun targetDimensions5984x3376At4096() {
        val (w, h) = BitmapLoader.targetDimensions(5984, 3376, 4096)
        assertEquals(4096, w)
        assertEquals(2310, h)
    }

    @Test
    fun targetDimensions3000x2000Unchanged() {
        val (w, h) = BitmapLoader.targetDimensions(3000, 2000, 4096)
        assertEquals(3000, w)
        assertEquals(2000, h)
    }

    @Test
    fun targetDimensions500x400Unchanged() {
        val (w, h) = BitmapLoader.targetDimensions(500, 400, 4096)
        assertEquals(500, w)
        assertEquals(400, h)
    }

    @Test
    fun targetDimensionsPortrait() {
        val (w, h) = BitmapLoader.targetDimensions(3376, 5984, 4096)
        assertEquals(2310, w)
        assertEquals(4096, h)
    }
}
