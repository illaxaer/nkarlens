package dev.nkarlens.ocr.rotation

import dev.nkarlens.ocr.BoundingBox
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
    const val MIN_MARGIN = 8f
    private val ROTATIONS = intArrayOf(0, 90, 180, 270)

    suspend fun decide(
        boxes: List<BoundingBox>,
        components: List<TextComponent>,
        imageW: Int,
        imageH: Int,
        prober: (BoundingBox, Int) -> Float,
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
            pool.sortedByDescending { area(it) }.take(MAX_PROBE_BOXES)
        } else {
            boxes.sortedByDescending { area(it) }.take(MAX_PROBE_BOXES)
        }
        if (candidates.isEmpty()) {
            return OrientationDecision(0, 0f, 0f, 0, 0, selectedCount)
        }

        val scores = FloatArray(ROTATIONS.size)
        for (i in ROTATIONS.indices) {
            val rot = ROTATIONS[i]
            val values = FloatArray(candidates.size) { j ->
                coroutineContext.ensureActive()
                prober(candidates[j], rot)
            }
            values.sortDescending()
            val top = minOf(TOP_SCORE_BOXES, values.size)
            var sum = 0f
            for (j in 0 until top) sum += values[j]
            scores[i] = if (top > 0) sum / top else 0f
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
        if (scores.size == 1) secondScore = 0f
        val bestScore = scores[bestIndex]
        val runnerUp = if (secondScore == Float.NEGATIVE_INFINITY) 0f else secondScore
        val rotation = if (bestScore >= MIN_SCORE && bestScore - runnerUp >= MIN_MARGIN) {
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

    private fun area(b: BoundingBox): Double =
        (b.right - b.left).toDouble() * (b.bottom - b.top).toDouble()
}
