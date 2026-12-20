package dev.nkarlens.domain

import dev.nkarlens.perspective.Pt
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PerspectiveAlignmentTest {
    @Test fun startBuildsValidDefaultQuad() {
        val s = PerspectiveAlignment.start(applied = false, appliedQuad = null, imageW = 1000, imageH = 800)
        assertTrue(s.active)
        assertTrue(s.valid)
        assertFalse(s.applied)
        assertFalse(s.autoSuggested)
        assertTrue(s.quad.size == 4)
    }

    @Test fun startRestoresAppliedQuadAndFlag() {
        val saved = listOf(Pt(10.0, 20.0), Pt(900.0, 30.0), Pt(880.0, 700.0), Pt(20.0, 690.0))
        val s = PerspectiveAlignment.start(applied = true, appliedQuad = saved, imageW = 1000, imageH = 800)
        assertTrue(s.applied)
        assertEqualsPt(saved[1], s.quad[1])
    }

    @Test fun moveCornerClampsToImageAndMarksManual() {
        var s = PerspectiveAlignment.start(false, null, 1000, 800)
        s = PerspectiveAlignment.withSuggestion(s, listOf(Pt(10.0, 10.0), Pt(900.0, 10.0), Pt(900.0, 700.0), Pt(10.0, 700.0)), 1000, 800)
        assertTrue(s.autoSuggested)
        s = PerspectiveAlignment.moveCorner(s, 2, 2000.0, -50.0, 1000, 800)
        assertFalse(s.autoSuggested)
        assertTrue(s.manualEdited)
        assertEqualsPt(Pt(1000.0, 0.0), s.quad[2])
        assertFalse(s.valid) // moved corner onto the edge makes the quad degenerate/crossed
    }

    @Test fun crossingCornersBecomeInvalid() {
        var s = PerspectiveAlignment.start(false, null, 1000, 1000)
        // Move corner 0 far past corner 2 -> self-intersecting order.
        s = PerspectiveAlignment.moveCorner(s, 0, 900.0, 900.0, 1000, 1000)
        assertFalse(s.valid)
    }

    @Test fun suggestionIsIgnoredAfterManualEdit() {
        var s = PerspectiveAlignment.start(false, null, 1000, 1000)
        s = PerspectiveAlignment.moveCorner(s, 0, 200.0, 200.0, 1000, 1000)
        val suggested = listOf(Pt(10.0, 10.0), Pt(900.0, 10.0), Pt(900.0, 900.0), Pt(10.0, 900.0))
        val next = PerspectiveAlignment.withSuggestion(s, suggested, 1000, 1000)
        assertEqualsPt(s.quad[0], next.quad[0])
        assertFalse(next.autoSuggested)
    }

    private fun assertEqualsPt(a: Pt, b: Pt) {
        org.junit.Assert.assertEquals(a.x, b.x, 1e-6)
        org.junit.Assert.assertEquals(a.y, b.y, 1e-6)
    }
}
