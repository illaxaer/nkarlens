package dev.nkarlens.ocr.rotation

import dev.nkarlens.ocr.BoundingBox
import dev.nkarlens.ocr.OcrProbe
import dev.nkarlens.ocr.TextComponent
import dev.nkarlens.perspective.AutoQuadDetector
import kotlinx.coroutines.ensureActive
import kotlin.coroutines.coroutineContext

data class OrientationDecision(
    val rotationDegrees: Int,
    val score: Float,
    val runnerUpScore: Float,
    val probeBoxes: Int,
    val probeCount: Int,
    val selectedComponents: Int,
)

object TextOrientation {
    const val MAX_PROBE_BOXES = 5
    const val TOP_SCORE_BOXES = 3
    const val MIN_SCORE = 45f
    const val MIN_MARGIN = 12f
    const val MIN_PROBE_CHARS = 3
    const val MAX_CHAR_WEIGHT = 40
    private val ROTATIONS = intArrayOf(0, 90, 180, 270)

    suspend fun decide(
        boxes: List<BoundingBox>,
        components: List<TextComponent>,
        imageW: Int,
        imageH: Int,
        prober: (BoundingBox, Int) -> OcrProbe,
    ): OrientationDecision {
        val selected = if (components.isEmpty()) {
            emptyList()
        } else {
            AutoQuadDetector.dominantClusterComponents(components, imageW, imageH)
        }
        val selectedCount = selected.size
        if (selected.isEmpty() && boxes.isEmpty()) {
            return OrientationDecision(0, 0f, 0f, 0, 0, selectedCount)
        }

        val candidates = if (selected.isNotEmpty()) {
            val matched = boxes.filter { box ->
                val cx = (box.left + box.right) / 2.0
                val cy = (box.top + box.bottom) / 2.0
                selected.any { c ->
                    cx >= c.bbox.left && cx <= c.bbox.right &&
                        cy >= c.bbox.top && cy <= c.bbox.bottom
                }
            }
            val pool = if (matched.isNotEmpty()) matched else selected.map { it.bbox }
            pool.filter { isTextLike(it, imageW, imageH) }
                .sortedByDescending { area(it) }.take(MAX_PROBE_BOXES)
        } else {
            boxes.filter { isTextLike(it, imageW, imageH) }
                .sortedByDescending { area(it) }.take(MAX_PROBE_BOXES)
        }
        if (candidates.isEmpty()) {
            return OrientationDecision(0, 0f, 0f, 0, 0, selectedCount)
        }

        val weights = Array(ROTATIONS.size) { FloatArray(candidates.size) }
        val values = Array(ROTATIONS.size) { FloatArray(candidates.size) }
        val bestBoxRot = IntArray(candidates.size) { -1 }
        val bestBoxVal = FloatArray(candidates.size) { Float.NEGATIVE_INFINITY }
        for (r in ROTATIONS.indices) {
            val rot = ROTATIONS[r]
            for (j in candidates.indices) {
                coroutineContext.ensureActive()
                val probe = prober(candidates[j], rot)
                val effective = if (probe.charCount in 1 until MIN_PROBE_CHARS) {
                    0f
                } else {
                    probe.confidence.coerceIn(0f, 100f)
                }
                weights[r][j] = if (probe.charCount > 0) {
                    probe.charCount.coerceIn(1, MAX_CHAR_WEIGHT).toFloat()
                } else {
                    1f
                }
                values[r][j] = effective
                if (effective > bestBoxVal[j]) {
                    bestBoxVal[j] = effective
                    bestBoxRot[j] = r
                }
            }
        }
        val scores = FloatArray(ROTATIONS.size)
        for (r in ROTATIONS.indices) {
            val order = candidates.indices.sortedByDescending { values[r][it] }
            val top = minOf(TOP_SCORE_BOXES, order.size)
            var weightedSum = 0f
            var weightSum = 0f
            for (k in 0 until top) {
                val j = order[k]
                val w = weights[r][j]
                weightedSum += values[r][j] * w
                weightSum += w
            }
            scores[r] = if (weightSum > 0f) weightedSum / weightSum else 0f
        }
        var bestIndex = 0
        var secondScore = Float.NEGATIVE_INFINITY
        for (i in 1 until scores.size) {
            if (scores[i] > scores[bestIndex]) {
                secondScore = maxOf(secondScore, scores[bestIndex])
                bestIndex = i
            } else {
                secondScore = maxOf(secondScore, scores[i])
            }
        }
        val bestScore = scores[bestIndex]
        val runnerUp = if (secondScore == Float.NEGATIVE_INFINITY) 0f else secondScore
        // M-4: a non-zero rotation must clear a wider margin AND win a
        // consensus of the top representative boxes (2 of top 3 when possible).
        val topBoxes = candidates.indices
            .sortedByDescending { bestBoxVal[it] }
            .take(minOf(TOP_SCORE_BOXES, candidates.size))
        val votes = topBoxes.count { bestBoxRot[it] == bestIndex }
        val neededVotes = minOf(2, topBoxes.size)
        val consensus = bestIndex == 0 || votes >= neededVotes
        val rotation = if (bestScore >= MIN_SCORE && bestScore - runnerUp >= MIN_MARGIN && consensus) {
            ROTATIONS[bestIndex]
        } else {
            0
        }
        return OrientationDecision(
            rotationDegrees = rotation,
            score = bestScore,
            runnerUpScore = runnerUp,
            probeBoxes = candidates.size,
            probeCount = candidates.size * ROTATIONS.size,
            selectedComponents = selectedCount,
        )
    }

    /** M-3: reject QR codes, logos, illustrations and full-page background boxes. */
    private fun isTextLike(b: BoundingBox, imageW: Int, imageH: Int): Boolean {
        val w = b.right - b.left
        val h = b.bottom - b.top
        if (w <= 0 || h <= 0) return false
        val long = maxOf(w, h)
        val short = minOf(w, h)
        if (long < short * 1.3) return false
        val thicknessLimit = if (w >= h) imageH * 0.25 else imageW * 0.25
        if (short > thicknessLimit) return false
        return true
    }

    private fun area(b: BoundingBox): Double =
        (b.right - b.left).toDouble() * (b.bottom - b.top).toDouble()
}
