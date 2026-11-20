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
    fun unclipTenBySixExactBounds() {
        val w = 64; val h = 64
        // 10x6 solid blob at (10..19, 10..15). The 2x2 dilation spreads up-left,
        // so the component is 11x7 at (9..19, 9..15); mean 60/77 >= BOX_THRESH.
        // d = 1.5 * (11*7) / (2*(11+7)) = 3.20833 (unclip uses the DILATED dims;
        // the desktop reference does the same -- the plan's literal 5.625 from
        // the pre-dilation dims is a plan-text slip, not the port's behavior).
        // x10 mapping to a 640 image: left/top = iround(5.79167*10) = 58,
        // right = iround(22.20833*10) = 222, bottom = iround(18.20833*10) = 182.
        val map = makeMap(w, h) { x, y ->
            if (x in 10..19 && y in 10..15) 1.0f else 0.0f
        }
        val boxes = DetPostprocess.process(map, w, h, 640, 640)
        assertEquals(1, boxes.size)
        val b = boxes[0]
        assertEquals(58, b.left)
        assertEquals(58, b.top)
        assertEquals(222, b.right)
        assertEquals(182, b.bottom)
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
    fun componentMeanNotBboxMeanKeepsLShape() {
        val w = 64; val h = 64
        // L-shape: vertical arm x2..6 y2..30 plus horizontal arm x2..40 y26..30,
        // all 1.0. After the 2x2 up-left dilation the arms merge into one
        // 8-connected component of 384 px containing all 315 mask px:
        // component mean 315/384 = 0.82 >= BOX_THRESH -> kept.
        // The axis-aligned bbox is x1..40 y1..30 (40x30): bbox mean
        // 315/1200 = 0.26 < 0.6 -> dropped under the plan-literal
        // "mean of map over axis-aligned bbox" semantics.
        // Pins the documented ruling: box_thresh scores the COMPONENT pixels,
        // not the bbox (see docs/testing/e2e-matched-reference.md, Deviations).
        val map = makeMap(w, h) { x, y ->
            if ((x in 2..6 && y in 2..30) || (x in 2..40 && y in 26..30)) 1.0f else 0.0f
        }
        val boxes = DetPostprocess.process(map, w, h, 640, 640)
        assertEquals(1, boxes.size)
    }

    @Test
    fun emptyMapReturnsEmpty() {
        val map = FloatArray(16 * 16) { 0.0f }
        val boxes = DetPostprocess.process(map, 16, 16, 160, 160)
        assertTrue(boxes.isEmpty())
    }

    @Test
    fun candidateCapLimitsBoxesToThousand() {
        val w = 256; val h = 256
        // 4x4 solid blobs: dilated component is 5x5, mean 16/25 = 0.64 >=
        // BOX_THRESH, so every blob survives filtering and only
        // MAX_CANDIDATES caps the result. A 6-px step leaves exactly one
        // dilated column/row between neighbours, keeping components separate.
        val map = FloatArray(w * h) { 0.0f }
        for (gy in 0 until 42) {
            for (gx in 0 until 42) {
                val x0 = 1 + 6 * gx
                val y0 = 1 + 6 * gy
                for (y in y0..y0 + 3) for (x in x0..x0 + 3) map[y * w + x] = 1.0f
            }
        }
        // 42*42 = 1764 blobs, all equal-size -> stable row-major order, cap at 1000.
        val boxes = DetPostprocess.process(map, w, h, 2560, 2560)
        assertEquals(1000, boxes.size)
    }
}
