package dev.nkarlens.perspective

import dev.nkarlens.ocr.TextComponent
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

data class AutoQuadInfo(
    val nAll: Int = 0,
    val nClusters: Int = 0,
    val nMerged: Int = 0,
    val nSelected: Int = 0,
    val robustOrientDeg: Double? = null,
    val orientedDeg: Double? = null,
    val snapped: Boolean = false,
    /** Share of selected component sample points inside the final quad. */
    val coverage: Double = 1.0,
    /** Number of selected components with at least one point outside the quad. */
    val nCut: Int = 0,
    /** Average edge-snap line score when snapping was attempted. */
    val snapScore: Double = 1.0,
    /** True when edge snapping could not produce a usable quad. */
    val snapFailed: Boolean = false,
)

data class AutoQuadResult(
    val quad: List<Pt>?,
    val info: AutoQuadInfo = AutoQuadInfo(),
)

/**
 * Pure-Kotlin port of the desktop auto-corner pipeline:
 * connected text components -> spatial clusters -> paragraph merge -> document
 * cluster selection -> outlier prune -> robust text orientation -> constrained
 * perspective quad -> conservative edge snap.
 */
object AutoQuadDetector {
    private data class Cluster(
        val comps: List<TextComponent>,
        val mass: Double,
    )

    private data class Node(
        val comps: List<TextComponent>,
        val mass: Double,
        val bbox: BoxD,
        val orient: Double?,
    )

    private fun box(c: TextComponent): BoxD = BoxD(
        c.bbox.left.toDouble(), c.bbox.top.toDouble(),
        c.bbox.right.toDouble(), c.bbox.bottom.toDouble(),
    )

    private fun compPoints(c: TextComponent): List<Pt> {
        val n = c.pointCount
        val out = ArrayList<Pt>(n)
        for (i in 0 until n) {
            out.add(Pt(c.points[i * 2].toDouble(), c.points[i * 2 + 1].toDouble()))
        }
        return out
    }

    private fun collectPoints(comps: List<TextComponent>): List<Pt> {
        val out = ArrayList<Pt>()
        for (c in comps) {
            val n = c.pointCount
            for (i in 0 until n) {
                out.add(Pt(c.points[i * 2].toDouble(), c.points[i * 2 + 1].toDouble()))
            }
        }
        return out
    }

    private fun unionBox(comps: List<TextComponent>): BoxD {
        var l = Double.MAX_VALUE; var t = Double.MAX_VALUE
        var r = -Double.MAX_VALUE; var b = -Double.MAX_VALUE
        for (c in comps) {
            val cb = box(c)
            if (cb.left < l) l = cb.left
            if (cb.top < t) t = cb.top
            if (cb.right > r) r = cb.right
            if (cb.bottom > b) b = cb.bottom
        }
        return BoxD(l, t, r, b)
    }

    internal fun estimateTextOrientation(comps: List<TextComponent>): Double? {
        val angles = ArrayList<Double>()
        val weights = ArrayList<Double>()
        for (c in comps) {
            val pts = compPoints(c)
            if (pts.size < 4) continue
            val pca = QuadMath.pca(pts) ?: continue
            val elong = pca.l1 / max(pca.l2, 1.0)
            val fac = QuadMath.clamp((elong - 1.3) / 2.0, 0.0, 1.0)
            if (fac <= 0.0) continue
            val w = pca.l1 * sqrt(max(c.area.toDouble(), 1.0)) * fac
            angles.add(pca.angle % Math.PI)
            weights.add(w)
        }
        if (angles.isEmpty()) return null
        fun circMean(a: List<Double>, w: List<Double>): Double {
            var cs = 0.0
            var sn = 0.0
            for (i in a.indices) {
                cs += w[i] * cos(2.0 * a[i])
                sn += w[i] * sin(2.0 * a[i])
            }
            return (0.5 * atan2(sn, cs)) % Math.PI
        }
        val a0 = circMean(angles, weights)
        val keptA = ArrayList<Double>()
        val keptW = ArrayList<Double>()
        for (i in angles.indices) {
            val diff = QuadMath.angleDiffModPi(angles[i], a0)
            if (diff < Math.toRadians(25.0)) {
                keptA.add(angles[i]); keptW.add(weights[i])
            }
        }
        return if (keptA.isNotEmpty()) circMean(keptA, keptW) else a0
    }

    internal fun robustTextOrientation(
        comps: List<TextComponent>,
        imageW: Int,
        imageH: Int,
    ): Double? {
        val total = comps.sumOf { it.area.toLong() }.toDouble()
        if (total <= 0.0) return null
        var nSig = 0
        val strong = ArrayList<Pair<Double, Double>>()
        for (c in comps) {
            if (c.pointCount < 4) continue
            val pts = compPoints(c)
            val pca = QuadMath.pca(pts) ?: continue
            val elong = pca.l1 / max(pca.l2, 1.0)
            val n = c.area.toDouble()
            if (elong >= 1.6 && n >= 0.02 * total) nSig++
            if (elong >= 2.0 && n >= 100.0) strong.add(Pair(n * elong, pca.angle % Math.PI))
        }
        if (nSig >= 2) {
            estimateTextOrientation(comps)?.let { return it }
        }
        val allPts = collectPoints(comps)
        if (allPts.isEmpty()) return null
        val hull = QuadMath.convexHull(allPts)
        val base = QuadMath.minAreaRectAngle(hull) ?: return null
        if (strong.isNotEmpty()) {
            val cands = doubleArrayOf(base, (base + Math.PI / 2.0) % Math.PI)
            var bestErr = Double.MAX_VALUE
            var best = base
            for (cand in cands) {
                var err = 0.0
                for ((w, a) in strong) err += w * QuadMath.angleDiffModPi(cand, a)
                if (err < bestErr) { bestErr = err; best = cand }
            }
            return best
        }
        return base
    }

    private fun clusterComponents(comps: List<TextComponent>, imageW: Int, imageH: Int): List<Cluster> {
        val n = comps.size
        if (n == 0) return emptyList()
        val diag = hypot(imageW.toDouble(), imageH.toDouble())
        val boxes = comps.map { box(it) }
        val parent = IntArray(n) { it }
        fun find(aIn: Int): Int {
            var a = aIn
            while (parent[a] != a) {
                parent[a] = parent[parent[a]]
                a = parent[a]
            }
            return a
        }
        fun union(a: Int, b: Int) {
            val ra = find(a); val rb = find(b)
            if (ra != rb) parent[rb] = ra
        }
        for (i in 0 until n) {
            val h1 = boxes[i].height
            for (j in i + 1 until n) {
                val avgH = 0.5 * (h1 + boxes[j].height)
                val tolX = max(2.5 * avgH, 0.03 * diag)
                val tolY = max(1.6 * avgH, 0.02 * diag)
                val (gx, gy) = boxes[i].gapTo(boxes[j])
                if (gx <= tolX && gy <= tolY) union(i, j)
            }
        }
        val groups = LinkedHashMap<Int, MutableList<Int>>()
        for (i in 0 until n) groups.getOrPut(find(i)) { ArrayList() }.add(i)
        val clusters = groups.values.map { idxs ->
            val sub = idxs.map { comps[it] }
            val mass = sub.sumOf { it.area * max(it.meanProb.toDouble(), 0.1) }
            Cluster(sub, mass)
        }
        return clusters.sortedByDescending { it.mass }
    }

    private fun orientDiff(a: Double, b: Double): Double = QuadMath.angleDiffModPi(a, b)

    private fun mergeParagraphClusters(
        clusters: List<Cluster>,
        imageW: Int,
        imageH: Int,
        mergeTolFrac: Double = 0.17,
        maxAngDiffDeg: Double = 25.0,
    ): List<Node> {
        val diag = hypot(imageW.toDouble(), imageH.toDouble())
        val nodes = clusters.map { c ->
            Node(c.comps, c.mass, unionBox(c.comps), estimateTextOrientation(c.comps))
        }.toMutableList()
        // Stage 1: close paragraph blocks (0.17 * diag, 25 deg).
        var changed = true
        val tol = mergeTolFrac * diag
        val maxAd = Math.toRadians(maxAngDiffDeg)
        while (changed) {
            changed = false
            outer@ for (i in nodes.indices) {
                for (j in i + 1 until nodes.size) {
                    val a = nodes[i]; val b = nodes[j]
                    val (gx, gy) = a.bbox.gapTo(b.bbox)
                    if (hypot(gx, gy) > tol) continue
                    if (a.orient != null && b.orient != null && orientDiff(a.orient, b.orient) > maxAd) continue
                    val comps = a.comps + b.comps
                    nodes[i] = Node(comps, a.mass + b.mass, unionBox(comps), estimateTextOrientation(comps))
                    nodes.removeAt(j)
                    changed = true
                    break@outer
                }
            }
        }
        // Stage 2: join two substantial multi-line blocks separated by a large gap.
        val tol2 = 0.30 * diag
        val maxAd2 = Math.toRadians(15.0)
        changed = true
        while (changed) {
            changed = false
            outer@ for (i in nodes.indices) {
                for (j in i + 1 until nodes.size) {
                    val a = nodes[i]; val b = nodes[j]
                    if (a.comps.size < 3 || b.comps.size < 3) continue
                    val (gx, gy) = a.bbox.gapTo(b.bbox)
                    if (hypot(gx, gy) > tol2) continue
                    if (a.orient != null && b.orient != null && orientDiff(a.orient, b.orient) > maxAd2) continue
                    val comps = a.comps + b.comps
                    nodes[i] = Node(comps, a.mass + b.mass, unionBox(comps), estimateTextOrientation(comps))
                    nodes.removeAt(j)
                    changed = true
                    break@outer
                }
            }
        }
        return nodes.sortedByDescending { it.mass }
    }

    private fun chooseDocumentCluster(nodes: List<Node>): Node? {
        if (nodes.isEmpty()) return null
        return nodes.maxByOrNull { it.mass * (1.0 + 0.55 * ln(1.0 + it.comps.size)) }
    }

    private fun pruneOutliers(
        comps: List<TextComponent>,
        frac: Double = 0.03,
        gapMult: Double = 3.0,
    ): List<TextComponent> {
        val cur = comps.toMutableList()
        while (cur.size > 1) {
            val total = cur.sumOf { it.area.toLong() }.toDouble()
            if (total <= 0.0) break
            val order = cur.indices.sortedBy { cur[it].area }
            var removed = false
            for (i in order) {
                val c = cur[i]
                if (c.area / total >= frac) continue
                var l = Double.MAX_VALUE; var t = Double.MAX_VALUE
                var r = -Double.MAX_VALUE; var b = -Double.MAX_VALUE
                for (j in cur.indices) {
                    if (j == i) continue
                    val cb = box(cur[j])
                    if (cb.left < l) l = cb.left
                    if (cb.top < t) t = cb.top
                    if (cb.right > r) r = cb.right
                    if (cb.bottom > b) b = cb.bottom
                }
                val cb = box(c)
                val gx = max(0.0, max(cb.left - r, l - cb.right))
                val gy = max(0.0, max(cb.top - b, t - cb.bottom))
                val gap = hypot(gx, gy)
                val h = max(1.0, cb.height)
                if (gap > gapMult * h) {
                    cur.removeAt(i)
                    removed = true
                    break
                }
            }
            if (!removed) break
        }
        return cur
    }

    private data class SlopeFit(val slope: Double, val sBar: Double, val nUsed: Int)

    private fun estimateLineSlope(comps: List<TextComponent>, orient: Double): SlopeFit {
        val vx = -sin(orient)
        val vy = cos(orient)
        data class Row(val s: Double, val d: Double, val w: Double)
        val rows = ArrayList<Row>()
        for (c in comps) {
            val pts = compPoints(c)
            if (pts.size < 4) continue
            val pca = QuadMath.pca(pts) ?: continue
            val elong = pca.l1 / max(pca.l2, 1.0)
            val fac = QuadMath.clamp((elong - 1.3) / 2.0, 0.0, 1.0)
            if (fac <= 0.0) continue
            val ang = pca.angle
            var d = ((ang - orient + Math.PI / 2.0) % Math.PI + Math.PI) % Math.PI - Math.PI / 2.0
            if (kotlin.math.abs(d) > Math.toRadians(25.0)) continue
            val w = pca.l1 * sqrt(max(c.area.toDouble(), 1.0)) * fac
            val cb = box(c)
            val s = ((cb.left + cb.right) / 2.0) * vx + ((cb.top + cb.bottom) / 2.0) * vy
            rows.add(Row(s, d, w))
        }
        if (rows.size < 3) return SlopeFit(0.0, 0.0, 0)
        fun fit(rs: List<Row>): Pair<Double, Double> {
            val wSum = rs.sumOf { it.w }
            if (wSum <= 0.0) return Pair(0.0, 0.0)
            val sb = rs.sumOf { it.w * it.s } / wSum
            val db = rs.sumOf { it.w * it.d } / wSum
            val den = rs.sumOf { it.w * (it.s - sb) * (it.s - sb) }
            if (den < 1e-9) return Pair(0.0, db)
            val a = rs.sumOf { it.w * (it.s - sb) * (it.d - db) } / den
            return Pair(a, db)
        }
        val (a0, b0) = fit(rows)
        val residuals = rows.map { kotlin.math.abs(it.d - (a0 * it.s + b0)) }
        val sortedRes = residuals.sorted()
        val med = if (sortedRes.size % 2 == 0) {
            (sortedRes[sortedRes.size / 2 - 1] + sortedRes[sortedRes.size / 2]) / 2.0
        } else {
            sortedRes[sortedRes.size / 2]
        }
        val threshold = max(Math.toRadians(3.0), 3.0 * med)
        val kept = rows.filterIndexed { idx, _ -> residuals[idx] <= threshold }
        return if (kept.size >= 3) {
            val (a, b) = fit(kept)
            val wSum = kept.sumOf { it.w }
            val sBar = kept.sumOf { it.w * it.s } / wSum
            SlopeFit(a, sBar, kept.size)
        } else {
            val wSum = rows.sumOf { it.w }
            val sBar = rows.sumOf { it.w * it.s } / wSum
            SlopeFit(a0, sBar, rows.size)
        }
    }

    private data class AngleQuad(val q: List<Pt>?, val objective: Double)

    private fun supportC(theta: DoubleArray, hull: List<Pt>, margin: Double): DoubleArray {
        val c = DoubleArray(4)
        for (i in 0 until 4) {
            val nx = cos(theta[i]); val ny = sin(theta[i])
            var m = -Double.MAX_VALUE
            for (p in hull) {
                val proj = p.x * nx + p.y * ny
                if (proj > m) m = proj
            }
            c[i] = m + margin
        }
        return c
    }

    private const val MAX_CORNER_DIST_FRAC = 0.25

    private fun quadFromAngles(
        theta: DoubleArray,
        hull: List<Pt>,
        imageW: Int,
        imageH: Int,
        margin: Double,
    ): AngleQuad {
        val c = supportC(theta, hull, margin)
        val corners = ArrayList<Pt>(4)
        for (i in 0 until 4) {
            val j = (i + 1) % 4
            val p = QuadMath.intersectLines(
                Pt(cos(theta[i]), sin(theta[i])), c[i],
                Pt(cos(theta[j]), sin(theta[j])), c[j],
            ) ?: return AngleQuad(null, 1e18)
            corners.add(p)
        }
        if (!QuadMath.isConvex(corners)) return AngleQuad(null, 1e18)
        val area = QuadMath.area(corners)
        val diag = hypot(imageW.toDouble(), imageH.toDouble())
        var penSum = 0.0
        val wD = imageW.toDouble()
        val hD = imageH.toDouble()
        for (p in corners) {
            val out = max(0.0, -p.x) + max(0.0, p.x - wD) + max(0.0, -p.y) + max(0.0, p.y - hD)
            val r = out / diag
            penSum += r * r
        }
        val pen = penSum * wD * hD * 30.0
        // M-1: cap how far a corner may extrapolate away from the text hull.
        // Hull-tangent intersections have no data support beyond the text, so a
        // corner far out on the background/table is a sign of a bad side fit.
        val maxCornerGap = MAX_CORNER_DIST_FRAC * diag
        for (p in corners) {
            var best = Double.MAX_VALUE
            for (i in hull.indices) {
                val a = hull[i]
                val b = hull[(i + 1) % hull.size]
                val vx = b.x - a.x; val vy = b.y - a.y
                val len2 = vx * vx + vy * vy
                val t = if (len2 < 1e-12) 0.0 else ((p.x - a.x) * vx + (p.y - a.y) * vy) / len2
                val tc = t.coerceIn(0.0, 1.0)
                val d = hypot(p.x - (a.x + vx * tc), p.y - (a.y + vy * tc))
                if (d < best) best = d
            }
            if (best > maxCornerGap) return AngleQuad(null, 1e18)
        }
        return AngleQuad(corners, area + pen)
    }

    internal fun perspectiveQuad(
        comps: List<TextComponent>,
        imageW: Int,
        imageH: Int,
        marginFrac: Double = 0.0,
        orientRad: Double? = null,
        maxDevDeg: Double = 12.0,
        topbotDevDeg: Double = 2.0,
        angleReg: Double = 0.5,
        maxPerspDeg: Double = 18.0,
    ): Pair<List<Pt>?, Double?> {
        if (comps.isEmpty()) return Pair(null, null)
        val allPts = collectPoints(comps)
        if (allPts.size < 4) return Pair(null, null)
        val hull = QuadMath.convexHull(allPts)
        if (hull.size < 3) return Pair(null, null)
        val orient = orientRad ?: estimateTextOrientation(comps) ?: return Pair(null, null)
        val fit = estimateLineSlope(comps, orient)
        val slope = fit.slope
        val sBar = fit.sBar
        val nSlope = fit.nUsed
        val vx = -sin(orient); val vy = cos(orient)
        var sMin = Double.MAX_VALUE; var sMax = -Double.MAX_VALUE
        for (p in allPts) {
            val s = p.x * vx + p.y * vy
            if (s < sMin) sMin = s
            if (s > sMax) sMax = s
        }
        val maxP = Math.toRadians(maxPerspDeg)
        val deltaMin = QuadMath.clamp(slope * (sMin - sBar), -maxP, maxP)
        val deltaMax = QuadMath.clamp(slope * (sMax - sBar), -maxP, maxP)
        val priors = doubleArrayOf(
            orient,
            orient + Math.PI / 2.0 + deltaMax,
            orient + Math.PI,
            orient + 3.0 * Math.PI / 2.0 + deltaMin,
        )
        val devLimits = doubleArrayOf(
            Math.toRadians(maxDevDeg),
            Math.toRadians(topbotDevDeg),
            Math.toRadians(maxDevDeg),
            Math.toRadians(topbotDevDeg),
        )
        val diag = hypot(imageW.toDouble(), imageH.toDouble())
        val marginPx = marginFrac * diag
        val regScale = angleReg * imageW.toDouble() * imageH.toDouble()
        val dev = DoubleArray(4)

        fun evalDev(dv: DoubleArray): AngleQuad {
            val theta = DoubleArray(4) { priors[it] + dv[it] }
            val qa = quadFromAngles(theta, hull, imageW, imageH, marginPx)
            if (qa.q == null) return AngleQuad(null, 1e30)
            var sq = 0.0
            for (x in dv) sq += x * x
            return AngleQuad(qa.q, qa.objective + regScale * sq)
        }

        var best = evalDev(dev)
        if (best.q == null) return Pair(null, null)
        val rounds = arrayOf(
            Pair(2.0, 1.0),
            Pair(0.75, 0.5),
            Pair(0.25, 0.25),
        )
        for ((rnd, cfg) in rounds.withIndex()) {
            val (stepDeg, spanScale) = cfg
            for (i in 0 until 4) {
                val base = dev[i]
                val lim = if (rnd > 0) devLimits[i] * spanScale else devLimits[i]
                val lo = max(-devLimits[i], base - lim)
                val hi = min(devLimits[i], base + lim)
                var steps = Math.round((hi - lo) / Math.toRadians(stepDeg)).toInt()
                if (steps < 1) steps = 1
                var bestV = base
                for (k in 0..steps) {
                    val valI = lo + (hi - lo) * k / steps.toDouble()
                    val cand = dev.copyOf()
                    cand[i] = valI
                    val qa = evalDev(cand)
                    if (qa.q != null && qa.objective < best.objective - 1e-6) {
                        best = qa
                        bestV = valI
                    }
                }
                dev[i] = bestV
            }
        }
        var q = best.q!!
        val wD = imageW.toDouble(); val hD = imageH.toDouble()
        if (q.any { it.x < -0.25 * wD || it.x > 1.25 * wD || it.y < -0.25 * hD || it.y > 1.25 * hD }) {
            return Pair(null, null)
        }
        // M-2: clamping an out-of-frame corner can cut a little text. Keep the
        // clamped quad as a suggestion but report the cut in AutoQuadInfo so
        // AutoAlignPolicy refuses to apply it silently.
        q = q.map { Pt(it.x.coerceIn(0.0, wD), it.y.coerceIn(0.0, hD)) }
        if (!QuadMath.isConvex(q) || QuadMath.area(q) < QuadMath.MIN_AREA_FRAC * wD * hD) {
            return Pair(null, null)
        }
        q = QuadMath.orderQuad(q)
        return Pair(q, Math.toDegrees(orient) % 180.0)
    }

    internal fun dominantClusterComponents(
        components: List<TextComponent>,
        imageW: Int,
        imageH: Int,
    ): List<TextComponent> {
        if (components.isEmpty() || imageW <= 0 || imageH <= 0) return emptyList()
        val clusters = clusterComponents(components, imageW, imageH)
        val merged = mergeParagraphClusters(clusters, imageW, imageH)
        val doc = chooseDocumentCluster(merged) ?: return components
        return pruneOutliers(doc.comps)
    }

    internal data class TextCoverage(val coverage: Double, val nCut: Int)

    internal fun textCoverage(quad: List<Pt>, comps: List<TextComponent>, tolerance: Double = 1.0): TextCoverage {
        var total = 0
        var inside = 0
        var cut = 0
        for (c in comps) {
            val n = c.pointCount
            if (n <= 0) continue
            var compCut = false
            for (i in 0 until n) {
                val p = Pt(c.points[i * 2].toDouble(), c.points[i * 2 + 1].toDouble())
                total++
                if (QuadMath.containsPoint(quad, p, tolerance)) inside++ else compCut = true
            }
            if (compCut) cut++
        }
        val cov = if (total == 0) 1.0 else inside.toDouble() / total.toDouble()
        return TextCoverage(cov, cut)
    }

    fun detect(
        components: List<TextComponent>,
        imageW: Int,
        imageH: Int,
        gradientMap: GradientMap? = null,
        marginFrac: Double = 0.01,
    ): AutoQuadResult {
        if (components.isEmpty() || imageW <= 0 || imageH <= 0) return AutoQuadResult(null)
        val clusters = clusterComponents(components, imageW, imageH)
        val merged = mergeParagraphClusters(clusters, imageW, imageH)
        val doc = chooseDocumentCluster(merged)
        var sel = doc?.comps ?: components
        sel = pruneOutliers(sel)
        val ori = robustTextOrientation(sel, imageW, imageH)
        val (q0, orientDeg) = perspectiveQuad(
            sel, imageW, imageH, marginFrac = marginFrac, orientRad = ori,
        )
        var q = q0
        var snapped = false
        var snapScore = 1.0
        var snapFailed = false
        if (q != null && gradientMap != null) {
            val snap = EdgeSnapper.snapQuad(q, sel, gradientMap)
            snapScore = snap.score
            snapFailed = snap.failed
            if (snap.changed && !snap.failed) {
                // Work-grid rounding (workW = round(imageW * scale)) can map a
                // snapped edge at workW back slightly past imageW when dividing
                // by scale. Clamp to the real image bounds like the desktop
                // pipeline does; any resulting text cut is reported in
                // AutoQuadInfo and gates the automatic apply below.
                val clamped = QuadMath.clampToImage(snap.quad, imageW, imageH)
                if (QuadMath.isValidQuad(clamped, imageW, imageH)) {
                    q = QuadMath.orderQuad(clamped)
                    snapped = true
                }
            }
        }
        val coverage = if (q != null) textCoverage(q, sel) else TextCoverage(0.0, sel.size)
        val info = AutoQuadInfo(
            nAll = components.size,
            nClusters = clusters.size,
            nMerged = merged.size,
            nSelected = sel.size,
            robustOrientDeg = ori?.let { Math.toDegrees(it) % 180.0 },
            orientedDeg = orientDeg,
            snapped = snapped,
            coverage = coverage.coverage,
            nCut = coverage.nCut,
            snapScore = snapScore,
            snapFailed = snapFailed,
        )
        return AutoQuadResult(q, info)
    }

    /** Default starting quad when auto detection is unavailable: a central crop. */
    fun defaultQuad(imageW: Int, imageH: Int, inset: Double = 0.08): List<Pt> {
        val l = imageW * inset
        val t = imageH * inset
        val r = imageW * (1.0 - inset)
        val b = imageH * (1.0 - inset)
        return listOf(Pt(l, t), Pt(r, t), Pt(r, b), Pt(l, b))
    }
}
