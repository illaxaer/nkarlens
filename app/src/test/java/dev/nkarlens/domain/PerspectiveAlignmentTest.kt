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

    @Test fun resumePendingRestoresQuadAndClearsBusy() {
        val quad = listOf(Pt(10.0, 20.0), Pt(900.0, 30.0), Pt(880.0, 700.0), Pt(20.0, 690.0))
        val pending = AlignmentState(
            active = false, applied = true, quad = quad, valid = true,
            autoSuggested = true, suggesting = false, manualEdited = true, busy = true,
        )
        val resumed = PerspectiveAlignment.resumePending(pending, 1000, 800)
        assertTrue(resumed != null)
        resumed!!
        assertTrue(resumed.active)
        assertFalse(resumed.busy)
        assertFalse(resumed.suggesting)
        assertTrue(resumed.applied)
        assertTrue(resumed.autoSuggested)
        assertTrue(resumed.manualEdited)
        assertEqualsPt(quad[2], resumed.quad[2])
        assertTrue(resumed.valid)
    }

    @Test fun resumePendingRejectsInvalidQuad() {
        val crossing = listOf(Pt(900.0, 900.0), Pt(900.0, 10.0), Pt(10.0, 10.0), Pt(10.0, 900.0))
        val pending = AlignmentState(quad = crossing, active = false, busy = true)
        org.junit.Assert.assertNull(PerspectiveAlignment.resumePending(pending, 1000, 800))
        val wrongSize = AlignmentState(quad = listOf(Pt(0.0, 0.0)), active = false, busy = true)
        org.junit.Assert.assertNull(PerspectiveAlignment.resumePending(wrongSize, 1000, 800))
    }

    @Test fun clearBusyKeepsPendingQuadAndAppliedFlags() {
        val quad = listOf(Pt(10.0, 20.0), Pt(900.0, 30.0), Pt(880.0, 700.0), Pt(20.0, 690.0))
        val failed = AlignmentState(
            active = false, applied = false, quad = quad, valid = true,
            suggesting = true, busy = true,
        )
        val cleared = PerspectiveAlignment.clearBusy(failed)
        assertFalse(cleared.busy)
        assertFalse(cleared.suggesting)
        assertFalse(cleared.active)
        assertFalse(cleared.applied)
        assertEqualsPt(quad[0], cleared.quad[0])
    }

    private fun assertEqualsPt(a: Pt, b: Pt) {
        org.junit.Assert.assertEquals(a.x, b.x, 1e-6)
        org.junit.Assert.assertEquals(a.y, b.y, 1e-6)
    }
}
