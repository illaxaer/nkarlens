package dev.nkarlens.perspective

import dev.nkarlens.ocr.TextComponent
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Down-scaled gradient map for conservative edge snapping. Pure JVM: built from a
 * luminance array, so the same code is used on device and in unit tests.
 */
class GradientMap private constructor(
    val workW: Int,
    val workH: Int,
    val scale: Double,
    val gx: FloatArray,
    val gy: FloatArray,
    val gscale: Double,
    val px: FloatArray,
    val py: FloatArray,
    val pgx: FloatArray,
    val pgy: FloatArray,
) {
    val diag: Double = hypot(workW.toDouble(), workH.toDouble())

    companion object {
        /**
         * @param lum luminance of the already downscaled work image (row-major, length workW*workH)
         * @param scale work pixels per source pixel (uniform, as in the desktop spike)
         */
        fun fromLuminance(lum: FloatArray, workW: Int, workH: Int, scale: Double): GradientMap {
            require(lum.size >= workW * workH)
            val blurred = blur3(lum, workW, workH)
            val gx = FloatArray(workW * workH)
            val gy = FloatArray(workW * workH)
            val mag = FloatArray(workW * workH)
            for (y in 0 until workH) {
                val y0 = max(0, y - 1)
                val y1 = min(workH - 1, y + 1)
                for (x in 0 until workW) {
                    val x0 = max(0, x - 1)
                    val x1 = min(workW - 1, x + 1)
                    val sx = -blurred[y0 * workW + x0] + blurred[y0 * workW + x1] -
                        2f * blurred[y * workW + x0] + 2f * blurred[y * workW + x1] -
                        blurred[y1 * workW + x0] + blurred[y1 * workW + x1]
                    val sy = -blurred[y0 * workW + x0] - 2f * blurred[y0 * workW + x] - blurred[y0 * workW + x1] +
                        blurred[y1 * workW + x0] + 2f * blurred[y1 * workW + x] + blurred[y1 * workW + x1]
                    gx[y * workW + x] = sx
                    gy[y * workW + x] = sy
                    mag[y * workW + x] = hypot(sx.toDouble(), sy.toDouble()).toFloat()
                }
            }
            val sorted = mag.clone()
            sorted.sort()
            val p90 = sorted[(0.9 * (sorted.size - 1)).toInt().coerceIn(0, sorted.size - 1)].toDouble()
            val gscale = p90 + 1e-6
            // p90 is already the strong-edge threshold (0.15*gscale was always lower).
            val thr = p90
            var strongCount = 0
            for (v in mag) if (v >= thr) strongCount++
            val step = if (strongCount > 120000) max(1, strongCount / 120000) else 1
            val count = if (step == 1) strongCount else (strongCount + step - 1) / step
            val px = FloatArray(count)
            val py = FloatArray(count)
            val pgx = FloatArray(count)
            val pgy = FloatArray(count)
            var seen = 0
            var k = 0
            for (y in 0 until workH) for (x in 0 until workW) {
                val i = y * workW + x
                if (mag[i] >= thr) {
                    if (seen % step == 0 && k < count) {
                        px[k] = x.toFloat()
                        py[k] = y.toFloat()
                        pgx[k] = gx[i]
                        pgy[k] = gy[i]
                        k++
                    }
                    seen++
                }
            }
            return GradientMap(
                workW = workW, workH = workH, scale = scale,
                gx = gx, gy = gy, gscale = gscale,
                px = px.copyOf(k), py = py.copyOf(k),
                pgx = pgx.copyOf(k), pgy = pgy.copyOf(k),
            )
        }

        /** Separable 3x3 Gaussian, sigma ≈ 0.8 (matches the desktop reference). */
        private fun blur3(src: FloatArray, w: Int, h: Int): FloatArray {
            val sigma = 0.8
            val edge = exp(-0.5 / (sigma * sigma))
            val sum = 1.0 + 2.0 * edge
            val k0 = (edge / sum).toFloat()
            val k1 = (1.0 / sum).toFloat()
            val tmp = FloatArray(w * h)
            for (y in 0 until h) {
                for (x in 0 until w) {
                    val x0 = max(0, x - 1)
                    val x1 = min(w - 1, x + 1)
                    tmp[y * w + x] = k0 * src[y * w + x0] + k1 * src[y * w + x] + k0 * src[y * w + x1]
                }
            }
            val out = FloatArray(w * h)
            for (y in 0 until h) {
                val y0 = max(0, y - 1)
                val y1 = min(h - 1, y + 1)
                for (x in 0 until w) {
                    out[y * w + x] = k0 * tmp[y0 * w + x] + k1 * tmp[y * w + x] + k0 * tmp[y1 * w + x]
                }
            }
            return out
        }
    }

    internal fun bilinear(arr: FloatArray, x: Double, y: Double): Double {
        val cx = x.coerceIn(0.0, max(0.0, workW.toDouble() - 1.001))
        val cy = y.coerceIn(0.0, max(0.0, workH.toDouble() - 1.001))
        val x0 = floor(cx).toInt()
        val y0 = floor(cy).toInt()
        val x1 = min(x0 + 1, workW - 1)
        val y1 = min(y0 + 1, workH - 1)
        val fx = cx - x0
        val fy = cy - y0
        val a = arr[y0 * workW + x0] * (1 - fx) * (1 - fy)
        val b = arr[y0 * workW + x1] * fx * (1 - fy)
        val c = arr[y1 * workW + x0] * (1 - fx) * fy
        val d = arr[y1 * workW + x1] * fx * fy
        return (a + b + c + d).toDouble()
    }

    internal fun directional(nx: Double, ny: Double, x: Double, y: Double): Double {
        val tx = -ny
        val ty = nx
        var best = 0.0
        for (off in intArrayOf(-1, 0, 1)) {
            val sx = x + tx * off
            val sy = y + ty * off
            val gxv = bilinear(gx, sx, sy)
            val gyv = bilinear(gy, sx, sy)
            val v = abs(gxv * nx + gyv * ny)
            if (v > best) best = v
        }
        return best
    }

    internal data class LineScore(val score: Double, val strong: Double, val count: Int)

    internal fun lineScore(nx: Double, ny: Double, p1: Pt, p2: Pt): LineScore {
        val dx = p2.x - p1.x
        val dy = p2.y - p1.y
        val len = hypot(dx, dy)
        if (len < 8.0) return LineScore(0.0, 0.0, 0)
        val nSamples = 96
        val trim = 0.04
        var sum = 0.0
        var strong = 0
        var count = 0
        for (k in 0 until nSamples) {
            val t = trim + (1.0 - 2.0 * trim) * k / (nSamples - 1).toDouble()
            val x = p1.x + dx * t
            val y = p1.y + dy * t
            if (x < 0.0 || x >= workW || y < 0.0 || y >= workH) continue
            val dirv = directional(nx, ny, x, y)
            val norm = (dirv / gscale).coerceIn(0.0, 1.0)
            sum += norm
            if (norm > 0.35) strong++
            count++
        }
        if (count < max(8, (nSamples * 0.25).toInt())) return LineScore(0.0, 0.0, count)
        return LineScore(sum / count, strong.toDouble() / count, count)
    }

    internal data class Line(val nx: Double, val ny: Double, val c: Double)
}

data class QuadSnapResult(
    val quad: List<Pt>,
    val changed: Boolean,
    val failed: Boolean = false,
    val score: Double = 0.0,
)

/** Conservative edge snapping: moves sides outward to strong continuous image edges only. */
object EdgeSnapper {
    private fun quadFromLines(lines: Array<GradientMap.Line>): List<Pt>? {
        val q = ArrayList<Pt>(4)
        for (i in 0 until 4) {
            val l1 = lines[(i - 1 + 4) % 4]
            val l2 = lines[i]
            val p = QuadMath.intersectLines(Pt(l1.nx, l1.ny), l1.c, Pt(l2.nx, l2.ny), l2.c) ?: return null
            q.add(p)
        }
        return q
    }

    private fun validQuadWork(q: List<Pt>?, map: GradientMap): Boolean {
        if (q == null) return false
        if (!QuadMath.isConvex(q)) return false
        val tol = 0.15 * map.diag
        for (p in q) {
            if (p.x < -tol || p.x > map.workW + tol || p.y < -tol || p.y > map.workH + tol) return false
        }
        return QuadMath.area(q) >= QuadMath.MIN_AREA_FRAC * map.workW * map.workH
    }

    fun snapQuad(
        quadOrig: List<Pt>,
        components: List<TextComponent>,
        map: GradientMap,
        marginFrac: Double = 0.004,
        maxExpandFrac: Double = 0.16,
        maxAngDeg: Double = 5.0,
        angStep: Double = 1.5,
        passes: Int = 2,
        minScore: Double = 0.22,
        areaRatioMax: Double = 2.2,
        shiftPenMax: Double = 0.20,
        minGain: Double = 0.02,
    ): QuadSnapResult {
        val s = map.scale
        var q = quadOrig.map { Pt(it.x * s, it.y * s) }
        if (QuadMath.signedArea(q) <= 0.0) q = q.reversed()
        val initArea = QuadMath.area(q)
        // Work-coordinate hull of the selected text points.
        val allPts = ArrayList<Pt>()
        for (c in components) {
            val n = c.pointCount
            for (i in 0 until n) {
                allPts.add(Pt(c.points[i * 2].toDouble() * s, c.points[i * 2 + 1].toDouble() * s))
            }
        }
        val hull = QuadMath.convexHull(allPts)
        if (hull.size < 3) return QuadSnapResult(quadOrig, changed = false)
        val cx = q.sumOf { it.x } / 4.0
        val cy = q.sumOf { it.y } / 4.0
        val center = Pt(cx, cy)
        val marginPx = marginFrac * map.diag
        val maxExpand = maxExpandFrac * map.diag
        val lines = Array(4) { i ->
            val p0 = q[i]
            val p1 = q[(i + 1) % 4]
            val dx = p1.x - p0.x
            val dy = p1.y - p0.y
            val len = hypot(dx, dy)
            if (len < 1e-6) return QuadSnapResult(quadOrig, changed = false)
            var nx = dy / len
            var ny = -dx / len
            val mid = Pt((p0.x + p1.x) / 2.0, (p0.y + p1.y) / 2.0)
            if (nx * (mid.x - center.x) + ny * (mid.y - center.y) < 0.0) {
                nx = -nx; ny = -ny
            }
            val cMin = hull.maxOf { it.x * nx + it.y * ny } + marginPx
            var c = nx * p0.x + ny * p0.y
            if (c < cMin) c = cMin
            GradientMap.Line(nx, ny, c)
        }
        data class Best(val score: Double, val raw: Double, val line: GradientMap.Line, val ang: Double, val shift: Double)
        for (pass in 0 until passes) {
            for (i in 0 until 4) {
                val cur = lines[i]
                val qCur = quadFromLines(lines) ?: continue
                val p1Cur = qCur[i]
                val p2Cur = qCur[(i + 1) % 4]
                val scCur = map.lineScore(cur.nx, cur.ny, p1Cur, p2Cur)
                val curScore = 0.7 * scCur.score + 0.3 * scCur.strong
                val curAng = atan2(cur.ny, cur.nx)
                var best = Best(max(curScore, 0.0), max(curScore, 0.0), cur, 0.0, 0.0)
                val span = if (pass == 0) maxAngDeg else maxAngDeg / 2.0
                val step = if (pass == 0) angStep else angStep / 2.0
                val mid = Pt((q[i].x + q[(i + 1) % 4].x) / 2.0, (q[i].y + q[(i + 1) % 4].y) / 2.0)
                var da = -span
                while (da <= span + 1e-6) {
                    val th = curAng + Math.toRadians(da)
                    var nx = cos(th)
                    var ny = sin(th)
                    if (nx * (mid.x - center.x) + ny * (mid.y - center.y) < 0.0) {
                        nx = -nx; ny = -ny
                    }
                    val support = hull.maxOf { it.x * nx + it.y * ny } + marginPx
                    // Directional gradient histogram over strong edge points, filled in
                    // one pass without per-angle temporary arrays (keeps device cost low).
                    val bw = 1.5
                    val nb = (maxExpand / bw).toInt() + 1
                    val hist = DoubleArray(nb)
                    var nOk = 0
                    for (k in map.px.indices) {
                        val dirv = abs(map.pgx[k] * nx + map.pgy[k] * ny)
                        if (dirv <= 0.25 * map.gscale) continue
                        val r = map.px[k] * nx + map.py[k] * ny
                        if (r < support || r > support + maxExpand) continue
                        val idx = ((r - support) / bw).toInt().coerceIn(0, nb - 1)
                        hist[idx] += (dirv / map.gscale).coerceIn(0.0, 1.0)
                        nOk++
                    }
                    if (nOk >= 6) {
                        val ker = doubleArrayOf(1.0, 2.0, 3.0, 2.0, 1.0)
                        val hs = DoubleArray(nb)
                        for (j in 0 until nb) {
                            var acc = 0.0
                            for (d in -2..2) {
                                val jj = j + d
                                if (jj in 0 until nb) acc += hist[jj] * ker[d + 2]
                            }
                            hs[j] = acc / 9.0
                        }
                        val peaks = ArrayList<Pair<Double, Int>>()
                        for (j in 1 until nb - 1) {
                            if (hs[j] >= hs[j - 1] && hs[j] >= hs[j + 1] && hs[j] > 0.0) {
                                peaks.add(Pair(hs[j], j))
                            }
                        }
                        peaks.sortByDescending { it.first }
                        val chosen = ArrayList<Double>()
                        for ((_, j) in peaks) {
                            val off = support + (j + 0.5) * bw
                            if (off > support + maxExpand) continue
                            if (chosen.any { abs(off - it) < 6.0 }) continue
                            chosen.add(off)
                            if (chosen.size >= 5) break
                        }
                        for (cCand in chosen) {
                            val tryLines = lines.copyOf()
                            tryLines[i] = GradientMap.Line(nx, ny, cCand)
                            val ql = quadFromLines(tryLines)
                            if (ql == null || !validQuadWork(ql, map)) continue
                            val p1 = ql[i]
                            val p2 = ql[(i + 1) % 4]
                            val sc = map.lineScore(nx, ny, p1, p2)
                            if (sc.count < 16) continue
                            val eff = 0.7 * sc.score + 0.3 * sc.strong
                            val shiftFrac = (cCand - support) / max(maxExpand, 1e-6)
                            val valScore = eff - shiftPenMax * shiftFrac
                            if (valScore > best.score + minGain) {
                                best = Best(
                                    score = valScore,
                                    raw = eff,
                                    line = GradientMap.Line(nx, ny, cCand),
                                    ang = da,
                                    shift = cCand - support,
                                )
                            }
                        }
                    }
                    da += step
                }
                if (best.raw >= minScore) lines[i] = best.line
            }
        }
        val qsRaw = quadFromLines(lines)
        if (qsRaw == null || !validQuadWork(qsRaw, map)) {
            return QuadSnapResult(quadOrig, changed = false, failed = true)
        }
        var qs = qsRaw.map { Pt(it.x.coerceIn(0.0, map.workW.toDouble()), it.y.coerceIn(0.0, map.workH.toDouble())) }
        qs = QuadMath.orderQuad(qs)
        if (!QuadMath.isConvex(qs) || QuadMath.area(qs) < QuadMath.MIN_AREA_FRAC * map.workW * map.workH) {
            return QuadSnapResult(quadOrig, changed = false, failed = true)
        }
        if (QuadMath.area(qs) > areaRatioMax * initArea) {
            return QuadSnapResult(quadOrig, changed = false, failed = true)
        }
        val qsOrig = qs.map { Pt(it.x / s, it.y / s) }
        var scoreSum = 0.0
        for (i in 0 until 4) {
            val p0 = qs[i]
            val p1 = qs[(i + 1) % 4]
            val dx = p1.x - p0.x
            val dy = p1.y - p0.y
            val len = hypot(dx, dy)
            if (len < 1e-6) continue
            val nx = dy / len
            val ny = -dx / len
            scoreSum += map.lineScore(nx, ny, p0, p1).score
        }
        var changed = false
        for (i in 0 until 4) {
            if (hypot(qsOrig[i].x - quadOrig[i].x, qsOrig[i].y - quadOrig[i].y) > 1e-3) {
                changed = true; break
            }
        }
        return QuadSnapResult(qsOrig, changed = changed, score = scoreSum / 4.0)
    }
}
