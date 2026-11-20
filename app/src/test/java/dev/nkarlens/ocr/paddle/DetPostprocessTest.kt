package dev.nkarlens.ocr.paddle

import dev.nkarlens.ocr.BoundingBox
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DetPostprocessTest {

    private fun makeMap(w: Int, h: Int, fill: (Int, Int) -> Float): FloatArray {
        val a = FloatArray(w * h)
        for (y in 0 until h) for (x in 0 until w) a[y * w + x] = fill(x, y)
        return a
    }

    @Test
    fun singleBlobProducesOneBoxScaled() {
        val w = 32; val h = 32
        val map = makeMap(w, h) { x, y ->
            if (x in 10..14 && y in 10..14) 1.0f else 0.0f
        }
        val boxes = DetPostprocess.process(map, w, h, 320, 320)
        assertEquals(1, boxes.size)
        // proportional: map coords ~10 -> image ~100
        assertTrue(boxes[0].left in 60..80)
    }

    @Test
    fun lowMaxBlobProducesEmpty() {
        val w = 16; val h = 16
        val map = makeMap(w, h) { x, y ->
            if (x in 4..6 && y in 4..6) 0.2f else 0.0f
        }
        val boxes = DetPostprocess.process(map, w, h, 160, 160)
        assertTrue(boxes.isEmpty())
    }

    @Test
    fun lowMeanFilteredByBoxThresh() {
        val w = 16; val h = 16
        // blob of 0.5 (>0.3 mask) but mean 0.5 (<0.6)
        val map = makeMap(w, h) { x, y ->
            if (x in 4..6 && y in 4..6) 0.5f else 0.0f
        }
        val boxes = DetPostprocess.process(map, w, h, 160, 160)
        assertTrue(boxes.isEmpty())
    }

    @Test
    fun unclipTenBySix() {
        val w = 64; val h = 64
        // 10 wide x 6 high block at (10,10)
        val map = makeMap(w, h) { x, y ->
            if (x in 10..19 && y in 10..15) 1.0f else 0.0f
        }
        val boxes = DetPostprocess.process(map, w, h, 640, 640)
        assertEquals(1, boxes.size)
        // just ensure non-empty and within bounds
        val b = boxes[0]
        assertTrue(b.left >= 0 && b.right <= 640)
        assertTrue(b.top >= 0 && b.bottom <= 640)
    }

    @Test
    fun twoBlobsOnePxGapMergeAfterDilation() {
        val w = 16; val h = 16
        val map = makeMap(w, h) { x, y ->
            if ((x in 2..6 && y in 2..6) || (x in 8..12 && y in 2..6)) 1.0f else 0.0f
        }
        val boxes = DetPostprocess.process(map, w, h, 160, 160)
        assertEquals(1, boxes.size)
    }

    @Test
    fun unclipClampsToImageBounds() {
        val w = 8; val h = 8
        // blob at the corner so unclip extends outside
        val map = makeMap(w, h) { x, y ->
            if (x in 0..1 && y in 0..1) 1.0f else 0.0f
        }
        val boxes = DetPostprocess.process(map, w, h, 80, 80)
        assertEquals(1, boxes.size)
        val b = boxes[0]
        assertTrue(b.left >= 0)
        assertTrue(b.top >= 0)
        assertTrue(b.right <= 80)
        assertTrue(b.bottom <= 80)
    }

    @Test
    fun emptyMapReturnsEmpty() {
        val map = FloatArray(16 * 16) { 0.0f }
        val boxes = DetPostprocess.process(map, 16, 16, 160, 160)
        assertTrue(boxes.isEmpty())
    }

    @Test
    fun manyTinyBlobsCapped() {
        val w = 128; val h = 128
        val map = FloatArray(w * h) { 0.0f }
        var count = 0
        outer@ for (y in 0 until h step 3) {
            for (x in 0 until w step 3) {
                if (count >= 1100) break@outer
                map[y * w + x] = 1.0f
                count++
            }
        }
        val boxes = DetPostprocess.process(map, w, h, 1280, 1280)
        assertTrue(boxes.size <= 1000)
    }
}
