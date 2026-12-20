package dev.nkarlens.ocr.paddle

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DetPostprocessLayoutTest {
    @Test fun layoutBoxesMatchProcessAndExposeComponentPoints() {
        val w = 64
        val h = 64
        val map = FloatArray(w * h) { 0f }
        for (y in 10..15) for (x in 10..19) map[y * w + x] = 1f

        val boxes = DetPostprocess.process(map, w, h, 640, 640)
        val layout = DetPostprocess.processLayout(map, w, h, 640, 640)
        assertEquals(boxes, layout.boxes)
        assertEquals(1, layout.components.size)
        val c = layout.components[0]
        assertTrue(c.area > 0)
        assertEquals(c.area, c.pointCount.coerceAtMost(c.area))
        assertTrue(c.bbox.left in 80..110)
        assertTrue(c.bbox.top in 80..110)
        assertTrue(c.meanProb >= DetPostprocess.BOX_THRESH)
        assertTrue(c.points.isNotEmpty())
        // All sampled points lie inside the raw component bbox.
        for (i in 0 until c.pointCount) {
            val x = c.points[i * 2]
            val y = c.points[i * 2 + 1]
            assertTrue(x >= c.bbox.left - 1f && x <= c.bbox.right + 1f)
            assertTrue(y >= c.bbox.top - 1f && y <= c.bbox.bottom + 1f)
        }
    }

    @Test fun lowMeanComponentExcludedFromLayout() {
        val w = 16
        val h = 16
        val map = FloatArray(w * h) { 0f }
        for (y in 4..6) for (x in 4..6) map[y * w + x] = 0.5f
        val layout = DetPostprocess.processLayout(map, w, h, 160, 160)
        assertTrue(layout.boxes.isEmpty())
        assertTrue(layout.components.isEmpty())
    }
}
