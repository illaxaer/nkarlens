package dev.nkarlens.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class ZoomMathTest {
    private val delta = 0.01f

    @Test fun fitCentresImageWithLetterbox() {
        val s = ZoomMath.fit(1000, 500, 500, 500)
        assertEquals(0.5f, s.scale, delta)
        assertEquals(0f, s.dx, delta)
        assertEquals(125f, s.dy, delta)
    }

    @Test fun zoomKeepsTheFocusPointFixed() {
        val fit = ZoomMath.fit(1000, 500, 500, 500)
        val zoomed = ZoomMath.zoom(fit, 2f, 250f, 250f, 1000, 500, 500, 500)
        val before = fit.unmapPoint(250f, 250f)
        val after = zoomed.unmapPoint(250f, 250f)
        assertEquals(before.first, after.first, delta)
        assertEquals(before.second, after.second, delta)
    }

    @Test fun zoomClampsToFourTimesFit() {
        val fit = ZoomMath.fit(1000, 500, 500, 500)
        val zoomed = ZoomMath.zoom(fit, 100f, 250f, 250f, 1000, 500, 500, 500)
        assertEquals(2f, zoomed.scale, delta) // fit 0.5 × 4
    }

    @Test fun panClampsToImageEdges() {
        val fit = ZoomMath.fit(1000, 500, 500, 500)
        val zoomed = ZoomMath.zoom(fit, 2f, 250f, 250f, 1000, 500, 500, 500)
        val right = ZoomMath.pan(zoomed, 10_000f, 0f, 1000, 500, 500, 500)
        assertEquals(0f, right.dx, delta)
        val left = ZoomMath.pan(zoomed, -10_000f, 0f, 1000, 500, 500, 500)
        assertEquals(-500f, left.dx, delta) // view 500 − image 1000
    }

    @Test fun cornerDragKeepsInitialGrabOffset() {
        val moved = ZoomMath.dragPoint(
            handleX = 100f, handleY = 100f,
            touchDownX = 112f, touchDownY = 90f,
            currentX = 132f, currentY = 140f,
        )
        assertEquals(120f, moved.first, delta)
        assertEquals(150f, moved.second, delta)
    }

    @Test fun panAtFitIsIgnored() {
        val fit = ZoomMath.fit(1000, 500, 500, 500)
        val panned = ZoomMath.pan(fit, 100f, 100f, 1000, 500, 500, 500)
        assertEquals(fit.dx, panned.dx, delta)
        assertEquals(fit.dy, panned.dy, delta)
    }
}
