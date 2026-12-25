package dev.nkarlens.perspective

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.sqrt

enum class AutoAlignReason {
    APPLY, NO_QUAD, INVALID_QUAD, TINY_REGION, MULTI_CLUSTER, LOW_SELECTION,
    SNAP_FAILED, LOW_SNAP_SCORE, CUT_TEXT, LOW_COVERAGE, NO_BENEFIT
}

data class AutoAlignDecision(val apply: Boolean, val reason: AutoAlignReason)

object AutoAlignPolicy {
    const val MIN_AREA_FRAC = 0.12
    const val MIN_SELECTED_SHARE = 0.90
    const val MIN_TILT_DEG = 4.0
    const val MIN_EDGE_DEVIATION_DEG = 2.0
    const val MIN_INSET_FRAC = 0.06
    const val MIN_COVERAGE = 0.98
    const val MIN_SNAP_SCORE = 0.15

    fun decide(quad: List<Pt>?, info: AutoQuadInfo, imageW: Int, imageH: Int): AutoAlignDecision {
        if (quad == null || quad.size != 4) return AutoAlignDecision(false, AutoAlignReason.NO_QUAD)
        if (imageW <= 0 || imageH <= 0 || !QuadMath.isValidQuad(quad, imageW, imageH)) {
            return AutoAlignDecision(false, AutoAlignReason.INVALID_QUAD)
        }
        val ordered = QuadMath.orderQuad(quad)
        val areaFrac = QuadMath.area(ordered) / (imageW.toDouble() * imageH.toDouble())
        if (areaFrac < MIN_AREA_FRAC) return AutoAlignDecision(false, AutoAlignReason.TINY_REGION)
        if (info.nAll <= 0 || info.nClusters != 1 || info.nMerged != 1) {
            return AutoAlignDecision(false, AutoAlignReason.MULTI_CLUSTER)
        }
        val selectedShare = info.nSelected.toDouble() / info.nAll.toDouble()
        if (selectedShare < MIN_SELECTED_SHARE) {
            return AutoAlignDecision(false, AutoAlignReason.LOW_SELECTION)
        }
        if (info.snapped && info.snapFailed) {
            return AutoAlignDecision(false, AutoAlignReason.SNAP_FAILED)
        }
        if (info.nCut > 0) {
            return AutoAlignDecision(false, AutoAlignReason.CUT_TEXT)
        }
        if (info.coverage < MIN_COVERAGE) {
            return AutoAlignDecision(false, AutoAlignReason.LOW_COVERAGE)
        }
        if (info.snapped && info.snapScore < MIN_SNAP_SCORE) {
            return AutoAlignDecision(false, AutoAlignReason.LOW_SNAP_SCORE)
        }

        val tilt = info.robustOrientDeg?.let { normalizedTiltAbs(it) } ?: 0.0
        val maxEdgeDev = maxEdgeDeviationDeg(ordered)
        val inset = 1.0 - areaFrac
        val benefit = tilt >= MIN_TILT_DEG ||
            maxEdgeDev >= MIN_EDGE_DEVIATION_DEG ||
            inset >= MIN_INSET_FRAC
        return if (benefit) {
            AutoAlignDecision(true, AutoAlignReason.APPLY)
        } else {
            AutoAlignDecision(false, AutoAlignReason.NO_BENEFIT)
        }
    }

    private fun normalizedTiltAbs(deg: Double): Double {
        var d = deg % 180.0
        if (d < 0.0) d += 180.0
        if (d > 90.0) d -= 180.0
        return abs(d)
    }

    private fun maxEdgeDeviationDeg(quad: List<Pt>): Double {
        var maxDev = 0.0
        for (i in quad.indices) {
            val a = quad[i]
            val b = quad[(i + 1) % quad.size]
            val dx = b.x - a.x
            val dy = b.y - a.y
            if (sqrt(dx * dx + dy * dy) < 1e-9) continue
            val deg = Math.toDegrees(atan2(dy, dx))
            var d = deg % 90.0
            if (d < 0.0) d += 90.0
            if (d > 45.0) d -= 90.0
            maxDev = maxOf(maxDev, abs(d))
        }
        return maxDev
    }
}
