package dev.nkarlens.perspective

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QuadMathTest {
    private fun rect(l: Double, t: Double, r: Double, b: Double) =
        listOf(Pt(l, t), Pt(r, t), Pt(r, b), Pt(l, b))

    @Test fun areaAndOrderNormalizeClockwiseFromTopLeft() {
        val shuffled = listOf(Pt(10.0, 100.0), Pt(100.0, 10.0), Pt(10.0, 10.0), Pt(100.0, 100.0))
        val q = QuadMath.orderQuad(shuffled)
        assertEquals(Pt(10.0, 10.0), q[0])
        assertEquals(Pt(100.0, 10.0), q[1])
        assertEquals(Pt(100.0, 100.0), q[2])
        assertEquals(Pt(10.0, 100.0), q[3])
        assertEquals(8100.0, QuadMath.area(q), 1e-6)
        assertTrue(QuadMath.signedArea(q) > 0)
    }

    @Test fun convexAndSelfIntersectingQuads() {
        assertTrue(QuadMath.isConvex(rect(0.0, 0.0, 10.0, 10.0)))
        val bowTie = listOf(Pt(0.0, 0.0), Pt(10.0, 10.0), Pt(10.0, 0.0), Pt(0.0, 10.0))
        assertFalse(QuadMath.isConvex(bowTie))
        assertFalse(QuadMath.isValidQuad(bowTie, 100, 100))
        assertTrue(QuadMath.isValidQuad(rect(10.0, 10.0, 50.0, 50.0), 100, 100))
        assertFalse(QuadMath.isValidQuad(rect(10.0, 10.0, 10.0, 50.0), 100, 100))
        assertFalse(QuadMath.isValidQuad(rect(-5.0, 10.0, 50.0, 50.0), 100, 100))
    }

    @Test fun lineIntersectionAndParallelGuard() {
        val p = QuadMath.intersectLines(Pt(1.0, 0.0), 5.0, Pt(0.0, 1.0), 7.0)
        assertNotNull(p)
        assertEquals(5.0, p!!.x, 1e-9)
        assertEquals(7.0, p.y, 1e-9)
        assertEquals(null, QuadMath.intersectLines(Pt(1.0, 0.0), 5.0, Pt(1.0, 0.0), 7.0))
    }

    @Test fun convexHullDropsInteriorPoints() {
        val pts = rect(0.0, 0.0, 10.0, 10.0) + listOf(Pt(5.0, 5.0), Pt(2.0, 3.0))
        val hull = QuadMath.convexHull(pts)
        assertEquals(4, hull.size)
    }

    @Test fun minAreaRectAngleFindsAxisAlignedAndRotatedRect() {
        val a = QuadMath.minAreaRectAngle(QuadMath.convexHull(rect(0.0, 0.0, 100.0, 40.0)))
        assertNotNull(a)
        assertEquals(0.0, QuadMath.angleDiffModPi(a!!, 0.0), 1e-6)

        val angle = Math.toRadians(17.0)
        val c = Pt(50.0, 50.0)
        val u = Pt(Math.cos(angle), Math.sin(angle))
        val v = Pt(-Math.sin(angle), Math.cos(angle))
        val rotated = listOf(
            c + u * -60.0 + v * -20.0,
            c + u * 60.0 + v * -20.0,
            c + u * 60.0 + v * 20.0,
            c + u * -60.0 + v * 20.0,
        )
        val b = QuadMath.minAreaRectAngle(QuadMath.convexHull(rotated))
        assertNotNull(b)
        assertEquals(0.0, QuadMath.angleDiffModPi(b!!, angle), 1e-4)
    }

    @Test fun pcaFindsMajorAxis() {
        val angle = Math.toRadians(30.0)
        val pts = (0..50).map {
            val s = it / 50.0 * 100.0 - 50.0
            Pt(50.0 + Math.cos(angle) * s, 50.0 + Math.sin(angle) * s)
        }
        val pca = QuadMath.pca(pts)!!
        assertEquals(0.0, QuadMath.angleDiffModPi(pca.angle, angle), 1e-6)
        assertTrue(pca.l1 > pca.l2)
    }

    @Test fun rectifyOutputSizeCapsLongSideAndHonoursAspect() {
        val q = rect(0.0, 0.0, 3000.0, 2000.0)
        val size = RectifyMath.outputSize(q, 1500)
        assertEquals(1500, size.width)
        assertEquals(1000, size.height)
        assertEquals(3000, size.fullWidth)
        val small = RectifyMath.outputSize(rect(0.0, 0.0, 800.0, 1200.0), 2400)
        assertEquals(800, small.width)
        assertEquals(1200, small.height)
    }

    @Test fun containsPointHandlesEdgesAndOutside() {
        val q = rect(10.0, 10.0, 50.0, 50.0)
        assertTrue(QuadMath.containsPoint(q, Pt(30.0, 30.0)))
        assertTrue(QuadMath.containsPoint(q, Pt(10.0, 10.0)))
        assertTrue(QuadMath.containsPoint(q, Pt(10.0, 30.0), tolerance = 2.0))
        assertTrue(QuadMath.containsPoint(q, Pt(8.5, 30.0), tolerance = 2.0))
        org.junit.Assert.assertFalse(QuadMath.containsPoint(q, Pt(8.5, 30.0), tolerance = 1.0))
        org.junit.Assert.assertFalse(QuadMath.containsPoint(q, Pt(60.0, 30.0)))
        val clockwise = q.reversed()
        assertTrue(QuadMath.containsPoint(clockwise, Pt(30.0, 30.0)))
        org.junit.Assert.assertFalse(QuadMath.containsPoint(clockwise, Pt(0.0, 0.0)))
    }
}
