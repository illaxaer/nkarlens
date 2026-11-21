package dev.nkarlens.ocr.paddle

import dev.nkarlens.ocr.BoundingBox
import kotlin.math.max
import kotlin.math.min

/**
 * Same-row fragment merge over det boxes, applied before band sort and rec.
 *
 * Two boxes join when they share a text row (vertical overlap >= V_OVERLAP_FRAC of
 * the shorter height), sit close horizontally (gap <= GAP_K of the shorter height;
 * overlapping boxes always qualify), have similar heights (ratio <= H_RATIO_MAX) and
 * are both small enough to be text rather than blobs (height <= MAX_H_FRAC of the image).
 * Joins are transitive via union-find; each group is replaced by its bounding box.
 */
object BoxMerger {

    const val V_OVERLAP_FRAC = 0.6f
    const val GAP_K = 1.0f
    const val H_RATIO_MAX = 1.6f
    const val MAX_H_FRAC = 0.12f

    fun merge(boxes: List<BoundingBox>, imgW: Int, imgH: Int): List<BoundingBox> {
        val n = boxes.size
        val parent = IntArray(n) { it }

        fun find(i: Int): Int {
            var x = i
            while (parent[x] != x) {
                parent[x] = parent[parent[x]]
                x = parent[x]
            }
            return x
        }

        val maxH = MAX_H_FRAC * imgH
        for (i in 0 until n) {
            for (j in i + 1 until n) {
                if (mergeable(boxes[i], boxes[j], maxH)) {
                    parent[find(i)] = find(j)
                }
            }
        }

        val groups = LinkedHashMap<Int, BoundingBox>()
        for (i in 0 until n) {
            val root = find(i)
            val box = boxes[i]
            groups[root] = groups[root]?.union(box) ?: box
        }
        return groups.values.toList()
    }

    private fun mergeable(a: BoundingBox, b: BoundingBox, maxH: Float): Boolean {
        val hA = a.height
        val hB = b.height
        val hMin = min(hA, hB).toFloat()
        val hMax = max(hA, hB).toFloat()
        if (hMax > maxH) return false
        if (hMax > H_RATIO_MAX * hMin) return false
        val vOverlap = min(a.bottom, b.bottom) - max(a.top, b.top)
        if (vOverlap < V_OVERLAP_FRAC * hMin) return false
        val left = if (a.left <= b.left) a else b
        val right = if (left === a) b else a
        val gap = max(0, right.left - left.right)
        return gap <= GAP_K * hMin
    }
}
