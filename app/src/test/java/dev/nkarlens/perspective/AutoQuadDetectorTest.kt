package dev.nkarlens.perspective

import dev.nkarlens.ocr.BoundingBox
import dev.nkarlens.ocr.TextComponent
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.roundToInt

class AutoQuadDetectorTest {

    private fun lineComponent(
        l: Double, t: Double, r: Double, b: Double,
        n: Int = 300, meanProb: Float = 0.95f,
    ): TextComponent {
        val pts = FloatArray(n * 2)
        for (i in 0 until n) {
            val fx = i.toDouble() / (n - 1)
            // Two rows of points to make the component bbox span [l..r] x [t..b].
            val row = if (i % 2 == 0) t else b
            val y = t + (b - t) * (if (i % 2 == 0) 0.0 else 1.0)
            val x = l + (r - l) * fx
            pts[i * 2] = x.toFloat()
            pts[i * 2 + 1] = (if (i % 2 == 0) row else y).toFloat()
        }
        return TextComponent(
            bbox = BoundingBox(Math.round(l).toInt(), Math.round(t).toInt(), Math.round(r).toInt(), Math.round(b).toInt()),
            points = pts,
            area = n,
            meanProb = meanProb,
        )
    }

    private fun points(x0: Double, y0: Double, x1: Double, y1: Double, n: Int): FloatArray {
        val out = FloatArray(n * 2)
        for (i in 0 until n) {
            val f = i.toDouble() / (n - 1)
            out[i * 2] = (x0 + (x1 - x0) * f).toFloat()
            out[i * 2 + 1] = (y0 + (y1 - y0) * f).toFloat()
        }
        return out
    }

    @Test fun detectsHorizontalTextBlockAsQuad() {
        val comps = (0 until 6).map { i ->
            val y = 200.0 + i * 90.0
            val left = 150.0 + i * 5
            val right = 850.0 - i * 5
            val pts = FloatArray(4 * 200 * 2)
            var k = 0
            for (row in 0..3) {
                val yy = y + row * 12.0
                for (j in 0 until 200) {
                    val f = j / 199.0
                    pts[k++] = (left + (right - left) * f).toFloat()
                    pts[k++] = yy.toFloat()
                }
            }
            TextComponent(
                bbox = BoundingBox(left.toInt(), y.toInt(), right.toInt(), (y + 36).toInt()),
                points = pts,
                area = 800,
                meanProb = 0.95f,
            )
        }
        val res = AutoQuadDetector.detect(comps, 1000, 1000)
        val q = res.quad
        assertNotNull(q)
        assertTrue(QuadMath.isValidQuad(q!!, 1000, 1000))
        assertTrue(QuadMath.area(q) > 0.35 * 1_000_000)
        assertEquals(6, res.info.nSelected)
        assertEquals(1.0, res.info.coverage, 1e-6)
        assertEquals(0, res.info.nCut)
    }

    @Test fun prunesTinyDistantOutlierComponent() {
        val main = (0 until 4).map { i ->
            val y = 300.0 + i * 80.0
            lineComponent(200.0, y, 700.0, y + 30.0)
        }
        val outlier = TextComponent(
            bbox = BoundingBox(880, 880, 900, 900),
            points = points(880.0, 890.0, 900.0, 890.0, 20),
            area = 20,
            meanProb = 0.7f,
        )
        val res = AutoQuadDetector.detect(main + outlier, 1000, 1000)
        val q = res.quad
        assertNotNull(q)
        assertTrue(QuadMath.isValidQuad(q!!, 1000, 1000))
        // The quad stays around the main block, not stretched to the outlier corner.
        val maxX = q.maxOf { it.x }
        val maxY = q.maxOf { it.y }
        assertTrue("maxX=$maxX", maxX < 780.0)
        assertTrue("maxY=$maxY", maxY < 620.0)
    }

    @Test fun handlesSidewaysTextLines() {
        val comps = (0 until 5).map { i ->
            val x = 700.0 - i * 80.0
            val top = 200.0
            val bottom = 800.0
            val pts = FloatArray(4 * 150 * 2)
            var k = 0
            for (col in 0..3) {
                val xx = x + col * 12.0
                for (j in 0 until 150) {
                    val f = j / 149.0
                    pts[k++] = xx.toFloat()
                    pts[k++] = (top + (bottom - top) * f).toFloat()
                }
            }
            TextComponent(
                bbox = BoundingBox(x.toInt(), top.toInt(), (x + 36).toInt(), bottom.toInt()),
                points = pts,
                area = 600,
                meanProb = 0.95f,
            )
        }
        val res = AutoQuadDetector.detect(comps, 1000, 1000)
        val q = res.quad
        assertNotNull(q)
        assertTrue(QuadMath.isValidQuad(q!!, 1000, 1000))
        val ordered = QuadMath.orderQuad(q)
        val top = ordered[0].distanceTo(ordered[1])
        val side = ordered[1].distanceTo(ordered[2])
        assertTrue("sideways page should be tall: top=$top side=$side", side > top * 1.5)
        assertEquals(1.0, res.info.coverage, 1e-6)
        assertEquals(0, res.info.nCut)
    }

    @Test fun edgeSnapRefinesQuadToSyntheticPageEdges() {
        val w = 300
        val h = 300
        // Bright page on dark background: luminance steps at the page border.
        val lum = FloatArray(w * h) { i ->
            val x = i % w
            val y = i / w
            if (x in 60..239 && y in 70..229) 240f else 30f
        }
        val map = GradientMap.fromLuminance(lum, w, h, 1.0)
        val comps = (0 until 5).map { i ->
            val y = 100.0 + i * 22.0
            val pts = FloatArray(4 * 80 * 2)
            var k = 0
            for (row in 0..3) for (j in 0 until 80) {
                pts[k++] = (90.0 + 120.0 * j / 79.0).toFloat()
                pts[k++] = (y + row * 3.0).toFloat()
            }
            TextComponent(
                bbox = BoundingBox(90, y.toInt(), 210, (y + 12).toInt()),
                points = pts,
                area = 320,
                meanProb = 0.95f,
            )
        }
        val res = AutoQuadDetector.detect(comps, w, h, map)
        val q = res.quad
        assertNotNull(q)
        assertTrue(QuadMath.isValidQuad(q!!, w, h))
        assertTrue("expected edge snap to fire: ${res.info}", res.info.snapped)
        val ordered = QuadMath.orderQuad(q)
        assertTrue("left edge ${ordered[0].x} should approach page border 60", kotlin.math.abs(ordered[0].x - 60.0) < 12.0)
        assertTrue("top edge ${ordered[0].y} should approach page border 70", kotlin.math.abs(ordered[0].y - 70.0) < 12.0)
        assertTrue("right edge ${ordered[1].x} should approach page border 240", kotlin.math.abs(ordered[1].x - 240.0) < 12.0)
        assertTrue("bottom edge ${ordered[2].y} should approach page border 230", kotlin.math.abs(ordered[2].y - 230.0) < 12.0)
    }


    @Test fun edgeSnapClampsToImageWhenWorkGridScaleRoundsUp() {
        val w = 1003
        val h = 1200
        val scale = 1000.0 / h
        val workW = (w * scale).roundToInt() // 836, and 836 / scale > 1003
        val workH = (h * scale).roundToInt()
        assertTrue(workW / scale > w)
        val lum = FloatArray(workW * workH) { idx ->
            val x = idx % workW
            val y = idx / workW
            if (x in 40..834 && y in 60..940) 240f else 30f
        }
        val map = GradientMap.fromLuminance(lum, workW, workH, scale)
        val comps = (0 until 6).map { i ->
            val wy0 = 150.0 + i * 120.0
            val pts = FloatArray(4 * 80 * 2)
            var k = 0
            for (row in 0..3) for (j in 0 until 80) {
                val wx = 100.0 + (832.5 - 100.0) * j / 79.0
                val wy = wy0 + row * 18.0
                pts[k++] = (wx / scale).toFloat()
                pts[k++] = (wy / scale).toFloat()
            }
            val l = (100.0 / scale).toInt()
            val r = (832.5 / scale).toInt()
            val t = (wy0 / scale).toInt()
            TextComponent(
                bbox = BoundingBox(l, t, r, ((wy0 + 54.0) / scale).toInt()),
                points = pts,
                area = 320,
                meanProb = 0.95f,
            )
        }
        val res = AutoQuadDetector.detect(comps, w, h, map)
        val q = res.quad
        assertNotNull(q)
        assertTrue("expected snap: ${res.info}", res.info.snapped)
        assertTrue(QuadMath.isValidQuad(q!!, w, h))
        assertTrue(q.all { it.x <= w.toDouble() + 1e-6 && it.y <= h.toDouble() + 1e-6 })
    }

    @Test fun dominantClusterComponentsSelectsMassiveParagraphCluster() {
        val main = listOf(
            lineComponent(10.0, 10.0, 300.0, 40.0),
            lineComponent(10.0, 50.0, 300.0, 80.0),
            lineComponent(10.0, 90.0, 300.0, 120.0),
        )
        val noise = lineComponent(900.0, 900.0, 940.0, 930.0)
        val selected = AutoQuadDetector.dominantClusterComponents(main + noise, 1000, 1000)
        assertEquals(3, selected.size)
        assertTrue(selected.all { it.bbox.left == 10 })
    }

    @Test fun defaultQuadIsCenteredAndValid() {
        val q = AutoQuadDetector.defaultQuad(1000, 800)
        assertTrue(QuadMath.isValidQuad(q, 1000, 800))
        assertEquals(80.0, q[0].x, 1e-6)
        assertEquals(64.0, q[0].y, 1e-6)
    }


    @Test fun sheetNearFrameEdgeNeverReturnsQuadCuttingText() {
        // DSC_0042-like: tilted sheet whose right side runs close to the frame;
        // unbounded hull-tangent extrapolation used to place a corner on the
        // table and cut right-hand lines.
        val comps = ArrayList<TextComponent>()
        val lines = listOf(
            Triple(180.0, 240.0, 420.0), Triple(210.0, 500.0, 380.0),
            Triple(250.0, 900.0, 420.0), Triple(300.0, 870.0, 430.0),
            Triple(360.0, 880.0, 440.0), Triple(420.0, 860.0, 450.0),
            Triple(500.0, 880.0, 400.0), Triple(560.0, 840.0, 430.0),
            Triple(650.0, 830.0, 450.0), Triple(710.0, 800.0, 420.0),
            Triple(790.0, 780.0, 410.0), Triple(850.0, 760.0, 400.0),
        )
        for ((y, left, right) in lines) {
            val pts = FloatArray(4 * 60 * 2)
            var k = 0
            for (row in 0..3) for (j in 0 until 60) {
                val f = j / 59.0
                pts[k++] = (left + (right - left) * f).toFloat()
                pts[k++] = (y + row * 10.0).toFloat()
            }
            comps += TextComponent(
                bbox = BoundingBox(left.toInt(), y.toInt(), right.toInt(), (y + 30).toInt()),
                points = pts, area = 240, meanProb = 0.9f,
            )
        }
        val res = AutoQuadDetector.detect(comps, 1000, 1400)
        val q = res.quad
        assertNotNull("detector must still offer a suggestion for a tilted sheet", q)
        assertTrue(QuadMath.isValidQuad(q!!, 1000, 1400))
        assertTrue("coverage=${res.info.coverage}", res.info.coverage >= 0.98)
        org.junit.Assert.assertEquals("nCut=${res.info.nCut}", 0, res.info.nCut)
        val hull = QuadMath.convexHull(comps.flatMap { c ->
            (0 until c.pointCount).map { p -> Pt(c.points[p * 2].toDouble(), c.points[p * 2 + 1].toDouble()) }
        })
        for (corner in q) {
            var best = Double.MAX_VALUE
            for (i in hull.indices) {
                val a = hull[i]
                val b = hull[(i + 1) % hull.size]
                val vx = b.x - a.x
                val vy = b.y - a.y
                val len2 = vx * vx + vy * vy
                val t = if (len2 < 1e-12) 0.0 else (((corner.x - a.x) * vx + (corner.y - a.y) * vy) / len2).coerceIn(0.0, 1.0)
                val dx = corner.x - (a.x + vx * t)
                val dy = corner.y - (a.y + vy * t)
                best = minOf(best, kotlin.math.hypot(dx, dy))
            }
            assertTrue("corner far from text $best", best <= 1400.0 * 0.35)
        }
    }

    private fun assertEquals(expected: Int, actual: Int) =
        org.junit.Assert.assertEquals(expected.toLong(), actual.toLong())

    private fun assertEquals(expected: Double, actual: Double, delta: Double) =
        org.junit.Assert.assertEquals(expected, actual, delta)
}
