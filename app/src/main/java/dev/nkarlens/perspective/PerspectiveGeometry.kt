package dev.nkarlens.perspective

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** A point in image coordinates. Kept as Double so the geometry is exact and JVM-testable. */
data class Pt(val x: Double, val y: Double) {
    operator fun plus(o: Pt) = Pt(x + o.x, y + o.y)
    operator fun minus(o: Pt) = Pt(x - o.x, y - o.y)
    operator fun times(k: Double) = Pt(x * k, y * k)

    fun distanceTo(o: Pt): Double = hypot(x - o.x, y - o.y)
}

data class PcaInfo(
    val centerX: Double,
    val centerY: Double,
    val l1: Double,
    val l2: Double,
    /** Major-axis direction, radians mod pi. */
    val angle: Double,
)

/** Pure quadrilateral / convex-hull geometry shared by auto detection, UI and tests. */
object QuadMath {
    const val MIN_AREA_FRAC = 0.005

    fun signedArea(q: List<Pt>): Double {
        var s = 0.0
        for (i in q.indices) {
            val a = q[i]
            val b = q[(i + 1) % q.size]
            s += a.x * b.y - b.x * a.y
        }
        return 0.5 * s
    }

    fun area(q: List<Pt>): Double = abs(signedArea(q))

    fun isConvex(q: List<Pt>): Boolean {
        if (q.size != 4) return false
        var positive = true
        var negative = true
        for (i in 0 until 4) {
            val a = q[i]
            val b = q[(i + 1) % 4]
            val c = q[(i + 2) % 4]
            val cross = (b.x - a.x) * (c.y - b.y) - (b.y - a.y) * (c.x - b.x)
            if (cross <= 0.0) positive = false
            if (cross >= 0.0) negative = false
        }
        return positive || negative
    }

    /** Clockwise in screen coordinates (positive signed area), starting at the min x+y corner. */
    fun orderQuad(points: List<Pt>): List<Pt> {
        require(points.size == 4) { "A quad needs 4 points" }
        val cx = points.sumOf { it.x } / 4.0
        val cy = points.sumOf { it.y } / 4.0
        var ordered = points.sortedBy { atan2(it.y - cy, it.x - cx) }
        if (signedArea(ordered) < 0.0) ordered = ordered.reversed()
        val start = ordered.indices.minByOrNull { ordered[it].x + ordered[it].y } ?: 0
        return ordered.drop(start) + ordered.take(start)
    }

    /** True when the quad is a non-degenerate, convex, in-bounds image region. */
    fun isValidQuad(q: List<Pt>, imageW: Int, imageH: Int): Boolean {
        if (q.size != 4) return false
        if (!isConvex(q)) return false
        if (q.any { it.x < -0.001 || it.y < -0.001 || it.x > imageW + 0.001 || it.y > imageH + 0.001 }) {
            return false
        }
        return area(q) >= MIN_AREA_FRAC * imageW * imageH
    }

    fun clampToImage(q: List<Pt>, imageW: Int, imageH: Int): List<Pt> =
        q.map { Pt(it.x.coerceIn(0.0, imageW.toDouble()), it.y.coerceIn(0.0, imageH.toDouble())) }

    /** True when [p] lies inside convex [quad] within [tolerance] pixels of its edges. */
    fun containsPoint(quad: List<Pt>, p: Pt, tolerance: Double = 0.0): Boolean {
        if (quad.size != 4) return false
        val sign = if (signedArea(quad) >= 0.0) 1.0 else -1.0
        for (i in 0 until 4) {
            val a = quad[i]
            val b = quad[(i + 1) % 4]
            val dx = b.x - a.x
            val dy = b.y - a.y
            val len = hypot(dx, dy)
            if (len < 1e-9) continue
            val cross = sign * (dx * (p.y - a.y) - dy * (p.x - a.x))
            if (cross < -tolerance * len) return false
        }
        return true
    }

    fun intersectLines(n1: Pt, c1: Double, n2: Pt, c2: Double): Pt? {
        val det = n1.x * n2.y - n1.y * n2.x
        if (abs(det) < 1e-7) return null
        return Pt(
            x = (c1 * n2.y - c2 * n1.y) / det,
            y = (n1.x * c2 - n2.x * c1) / det,
        )
    }

    /** Andrew monotone chain convex hull. Returns hull vertices (order may be CW or CCW). */
    fun convexHull(points: List<Pt>): List<Pt> {
        if (points.size <= 2) return points.distinct()
        val pts = points.distinct().sortedWith(compareBy<Pt>({ it.x }, { it.y }))
        if (pts.size <= 2) return pts
        fun cross(o: Pt, a: Pt, b: Pt) =
            (a.x - o.x) * (b.y - o.y) - (a.y - o.y) * (b.x - o.x)
        val lower = ArrayList<Pt>()
        for (p in pts) {
            while (lower.size >= 2 && cross(lower[lower.size - 2], lower[lower.size - 1], p) <= 0.0) {
                lower.removeAt(lower.size - 1)
            }
            lower.add(p)
        }
        val upper = ArrayList<Pt>()
        for (i in pts.indices.reversed()) {
            val p = pts[i]
            while (upper.size >= 2 && cross(upper[upper.size - 2], upper[upper.size - 1], p) <= 0.0) {
                upper.removeAt(upper.size - 1)
            }
            upper.add(p)
        }
        lower.removeAt(lower.size - 1)
        upper.removeAt(upper.size - 1)
        return lower + upper
    }

    /** Major axis / elongation of a point cloud by 2x2 PCA. */
    fun pca(points: List<Pt>): PcaInfo? {
        if (points.size < 3) return null
        val n = points.size.toDouble()
        var cx = 0.0
        var cy = 0.0
        for (p in points) { cx += p.x; cy += p.y }
        cx /= n; cy /= n
        var cxx = 0.0
        var cxy = 0.0
        var cyy = 0.0
        for (p in points) {
            val dx = p.x - cx
            val dy = p.y - cy
            cxx += dx * dx
            cxy += dx * dy
            cyy += dy * dy
        }
        val div = max(n - 1.0, 1.0)
        cxx /= div; cxy /= div; cyy /= div
        val trace = cxx + cyy
        val disc = sqrt(max((cxx - cyy) * (cxx - cyy) + 4.0 * cxy * cxy, 0.0))
        val lambdaMax = (trace + disc) / 2.0
        val lambdaMin = (trace - disc) / 2.0
        val l1 = sqrt(max(lambdaMax, 1e-6))
        val l2 = sqrt(max(lambdaMin, 0.0))
        val angle = (0.5 * atan2(2.0 * cxy, cxx - cyy)) % Math.PI
        return PcaInfo(cx, cy, l1, l2, angle)
    }

    /**
     * Orientation (mod pi) of the minimum-area rectangle enclosing [hull].
     * Candidate rectangles align one side with a hull edge, so checking every
     * hull edge is exact for the rotating-calipers minimum-area rectangle.
     */
    fun minAreaRectAngle(hull: List<Pt>): Double? {
        if (hull.size < 3) return null
        var bestArea = Double.MAX_VALUE
        var bestAngle = 0.0
        for (i in hull.indices) {
            val a = hull[i]
            val b = hull[(i + 1) % hull.size]
            val dx = b.x - a.x
            val dy = b.y - a.y
            val len = hypot(dx, dy)
            if (len < 1e-9) continue
            val ux = dx / len
            val uy = dy / len
            val vx = -uy
            val vy = ux
            var minU = Double.MAX_VALUE; var maxU = -Double.MAX_VALUE
            var minV = Double.MAX_VALUE; var maxV = -Double.MAX_VALUE
            for (p in hull) {
                val pu = p.x * ux + p.y * uy
                val pv = p.x * vx + p.y * vy
                if (pu < minU) minU = pu
                if (pu > maxU) maxU = pu
                if (pv < minV) minV = pv
                if (pv > maxV) maxV = pv
            }
            val area = (maxU - minU) * (maxV - minV)
            if (area < bestArea) {
                bestArea = area
                bestAngle = atan2(dy, dx) % Math.PI
            }
        }
        return if (bestArea == Double.MAX_VALUE) null else bestAngle
    }

    fun angleDiffModPi(a: Double, b: Double): Double {
        var d = abs(a - b) % Math.PI
        if (d > Math.PI / 2.0) d = Math.PI - d
        return d
    }

    fun clamp(v: Double, lo: Double, hi: Double): Double = min(max(v, lo), hi)
}

/** Output size and aspect-preserving downscale for perspective rectification. */
object RectifyMath {
    const val DEFAULT_MAX_LONG_SIDE = 2200

    data class OutputSize(val width: Int, val height: Int, val fullWidth: Int, val fullHeight: Int)

    fun outputSize(quad: List<Pt>, maxLongSide: Int = DEFAULT_MAX_LONG_SIDE): OutputSize {
        require(quad.size == 4)
        val q = QuadMath.orderQuad(quad)
        val wTop = q[1].distanceTo(q[0])
        val wBottom = q[2].distanceTo(q[3])
        val hLeft = q[3].distanceTo(q[0])
        val hRight = q[2].distanceTo(q[1])
        val rw = max(2, Math.round((wTop + wBottom) / 2.0).toInt())
        val rh = max(2, Math.round((hLeft + hRight) / 2.0).toInt())
        val scale = min(1.0, maxLongSide.toDouble() / max(rw, rh))
        return OutputSize(
            width = max(2, Math.round(rw * scale).toInt()),
            height = max(2, Math.round(rh * scale).toInt()),
            fullWidth = rw,
            fullHeight = rh,
        )
    }
}

/** Bounding box in image coordinates with Double precision for component clustering. */
internal data class BoxD(val left: Double, val top: Double, val right: Double, val bottom: Double) {
    val width: Double get() = max(0.0, right - left)
    val height: Double get() = max(0.0, bottom - top)

    fun gapTo(other: BoxD): Pair<Double, Double> {
        val gx = max(0.0, max(other.left - right, left - other.right))
        val gy = max(0.0, max(other.top - bottom, top - other.bottom))
        return Pair(gx, gy)
    }
}
