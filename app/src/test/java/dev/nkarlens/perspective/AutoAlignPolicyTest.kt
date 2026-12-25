package dev.nkarlens.perspective

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoAlignPolicyTest {
    private fun info(
        nAll: Int = 10, nClusters: Int = 1, nMerged: Int = 1, nSelected: Int = 10,
        orient: Double? = 0.0, snapped: Boolean = false,
        coverage: Double = 1.0, nCut: Int = 0, snapScore: Double = 1.0,
        snapFailed: Boolean = false,
    ) = AutoQuadInfo(
        nAll, nClusters, nMerged, nSelected, orient, orient, snapped,
        coverage = coverage, nCut = nCut, snapScore = snapScore, snapFailed = snapFailed,
    )

    private fun rect(l: Double, t: Double, r: Double, b: Double) =
        listOf(Pt(l, t), Pt(r, t), Pt(r, b), Pt(l, b))

    @Test fun rejectsMissingOrInvalidQuad() {
        assertEquals(AutoAlignDecision(false, AutoAlignReason.NO_QUAD),
            AutoAlignPolicy.decide(null, info(), 1000, 1000))
        val crossed = listOf(Pt(0.0, 0.0), Pt(500.0, 500.0), Pt(500.0, 0.0), Pt(0.0, 500.0))
        assertEquals(AutoAlignReason.INVALID_QUAD,
            AutoAlignPolicy.decide(crossed, info(), 1000, 1000).reason)
    }

    @Test fun rejectsTinyRegion() {
        val d = AutoAlignPolicy.decide(rect(450.0, 450.0, 550.0, 550.0), info(), 1000, 1000)
        assertFalse(d.apply)
        assertEquals(AutoAlignReason.TINY_REGION, d.reason)
    }

    @Test fun rejectsMultipleClustersAndLowSelectionShare() {
        assertEquals(AutoAlignReason.MULTI_CLUSTER,
            AutoAlignPolicy.decide(rect(20.0, 20.0, 980.0, 980.0), info(nClusters = 2), 1000, 1000).reason)
        assertEquals(AutoAlignReason.MULTI_CLUSTER,
            AutoAlignPolicy.decide(rect(20.0, 20.0, 980.0, 980.0), info(nMerged = 2), 1000, 1000).reason)
        assertEquals(AutoAlignReason.LOW_SELECTION,
            AutoAlignPolicy.decide(rect(20.0, 20.0, 980.0, 980.0), info(nSelected = 8), 1000, 1000).reason)
    }

    @Test fun skipsAlreadyStraightFullFrame() {
        val d = AutoAlignPolicy.decide(rect(0.0, 0.0, 1000.0, 1000.0), info(), 1000, 1000)
        assertFalse(d.apply)
        assertEquals(AutoAlignReason.NO_BENEFIT, d.reason)
    }

    @Test fun appliesTiltedSingleDocumentEvenIfFullFrame() {
        val d = AutoAlignPolicy.decide(rect(0.0, 0.0, 1000.0, 1000.0), info(orient = -25.26), 1000, 1000)
        assertTrue(d.apply)
        assertEquals(AutoAlignReason.APPLY, d.reason)
    }

    @Test fun appliesPerspectiveQuadWithHorizontalAxisText() {
        val quad = listOf(Pt(0.0, 0.0), Pt(1000.0, 50.0), Pt(1000.0, 950.0), Pt(0.0, 1000.0))
        val d = AutoAlignPolicy.decide(quad, info(orient = 0.0), 1000, 1000)
        assertTrue(d.apply)
        assertEquals(AutoAlignReason.APPLY, d.reason)
    }

    @Test fun appliesSignificantStraightCrop() {
        val d = AutoAlignPolicy.decide(rect(100.0, 100.0, 900.0, 900.0), info(), 1000, 1000)
        assertTrue(d.apply)
        assertEquals(AutoAlignReason.APPLY, d.reason)
    }

    @Test fun appliesDevicePosterCase() {
        val quad = listOf(Pt(0.0, 989.0), Pt(1829.0, 281.0), Pt(2310.0, 3259.0), Pt(1260.0, 3988.0))
        val info = AutoQuadInfo(39, 1, 1, 39, -25.26, -25.26, true)
        assertEquals(AutoAlignReason.APPLY, AutoAlignPolicy.decide(quad, info, 2310, 4096).reason)
    }

    @Test fun rejectsQuadThatCutsOrDropsText() {
        val quad = rect(20.0, 20.0, 980.0, 980.0)
        assertEquals(AutoAlignReason.CUT_TEXT,
            AutoAlignPolicy.decide(quad, info(nCut = 1), 1000, 1000).reason)
        assertEquals(AutoAlignReason.LOW_COVERAGE,
            AutoAlignPolicy.decide(quad, info(coverage = 0.95), 1000, 1000).reason)
        // A cut is reported even when the snap score is also weak (DSC_0042).
        assertEquals(AutoAlignReason.CUT_TEXT,
            AutoAlignPolicy.decide(quad, info(snapped = true, nCut = 1, snapScore = 0.10), 1000, 1000).reason)
        // Exactly at the threshold gates pass.
        assertEquals(AutoAlignReason.APPLY,
            AutoAlignPolicy.decide(quad, info(coverage = 0.98), 1000, 1000).reason)
    }

    @Test fun rejectsFailedOrWeakEdgeSnap() {
        val quad = rect(20.0, 20.0, 980.0, 980.0)
        assertEquals(AutoAlignReason.SNAP_FAILED,
            AutoAlignPolicy.decide(quad, info(snapped = true, snapFailed = true), 1000, 1000).reason)
        assertEquals(AutoAlignReason.SNAP_FAILED,
            AutoAlignPolicy.decide(quad, info(snapped = true, snapFailed = true, snapScore = 0.9), 1000, 1000).reason)
        assertEquals(AutoAlignReason.LOW_SNAP_SCORE,
            AutoAlignPolicy.decide(quad, info(snapped = true, snapScore = 0.10), 1000, 1000).reason)
        assertEquals(AutoAlignReason.APPLY,
            AutoAlignPolicy.decide(quad, info(snapped = true, snapScore = AutoAlignPolicy.MIN_SNAP_SCORE), 1000, 1000).reason)
        // Snapping did not happen / failed without a snap: score is ignored.
        assertEquals(AutoAlignReason.APPLY,
            AutoAlignPolicy.decide(quad, info(snapped = false, snapScore = 0.0, snapFailed = true), 1000, 1000).reason)
    }

    @Test fun rejectsNoComponentsEvenWhenOtherFieldsLookValid() {
        assertEquals(AutoAlignReason.MULTI_CLUSTER,
            AutoAlignPolicy.decide(rect(20.0, 20.0, 980.0, 980.0), info(nAll = 0, nSelected = 0), 1000, 1000).reason)
    }
}
