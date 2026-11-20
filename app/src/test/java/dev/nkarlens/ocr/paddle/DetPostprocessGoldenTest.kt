package dev.nkarlens.ocr.paddle

import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Golden cross-check of the det postprocess against the desktop reference
 * (plan Task 5 Step 4, review item I5).
 *
 * The dumped probability maps are produced by tools/ocr-eval/dump_det_map.py
 * (reference det pipeline -> det.onnx -> raw float32) and the golden TSVs by
 * tools/ocr-eval/e2e_matched.py; both live outside the repo on this machine
 * only. The test replays the Kotlin DetPostprocess on the reference's own map,
 * so the comparison covers exactly the port's postprocess — interpolation
 * differences cannot leak in. It skips when the local corpus is absent.
 *
 * The golden TSV lists only lines that also survived rec filtering
 * (conf >= 50, non-empty text), so the assertion is containment: every golden
 * box must have a matching Kotlin det box within the plan's 2-px tolerance.
 * The port may legitimately produce extra boxes that rec later drops.
 */
class DetPostprocessGoldenTest {

    private val corpus = File("/mnt/temp/opencode/ocr-debug/results/e2e-matched-2000")
    private val tolerance = 2

    private class GoldenBox(val left: Int, val top: Int, val right: Int, val bottom: Int) {
        fun maxDiff(o: GoldenBox): Int = maxOf(
            kotlin.math.abs(left - o.left),
            kotlin.math.abs(top - o.top),
            kotlin.math.abs(right - o.right),
            kotlin.math.abs(bottom - o.bottom),
        )
    }

    private fun check(stem: String) {
        val metaFile = File(corpus, "$stem.detmap.meta")
        val mapFile = File(corpus, "$stem.detmap.f32")
        val tsvFile = File(corpus, "$stem.tsv")
        assumeTrue(
            "golden det dump for $stem is not present under $corpus",
            metaFile.isFile && mapFile.isFile && tsvFile.isFile,
        )

        val meta = metaFile.readLines().associate { line ->
            line.substringBefore("=") to line.substringAfter("=").toInt()
        }
        val mapW = meta.getValue("mapW")
        val mapH = meta.getValue("mapH")
        val imgW = meta.getValue("imgW")
        val imgH = meta.getValue("imgH")

        val probMap = FloatArray(mapW * mapH)
        ByteBuffer.wrap(mapFile.readBytes())
            .order(ByteOrder.LITTLE_ENDIAN)
            .asFloatBuffer()
            .get(probMap)

        val boxes = DetPostprocess.process(probMap, mapW, mapH, imgW, imgH)

        val golden = tsvFile.readLines()
            .filter { it.isNotBlank() }
            .map { line ->
                val f = line.split("\t")
                GoldenBox(f[0].toInt(), f[1].toInt(), f[2].toInt(), f[3].toInt())
            }

        assertTrue(
            "$stem: port found ${boxes.size} det boxes, golden has ${golden.size}",
            boxes.size >= golden.size,
        )

        val used = mutableSetOf<Int>()
        for (g in golden) {
            var bestIdx = -1
            var bestDiff = Int.MAX_VALUE
            for (i in boxes.indices) {
                if (i in used) continue
                val d = g.maxDiff(GoldenBox(boxes[i].left, boxes[i].top, boxes[i].right, boxes[i].bottom))
                if (d < bestDiff) {
                    bestDiff = d
                    bestIdx = i
                }
            }
            assertTrue(
                "$stem: golden box (${g.left}, ${g.top}, ${g.right}, ${g.bottom}) has no " +
                    "unmatched port box within $tolerance px",
                bestIdx >= 0 && bestDiff <= tolerance,
            )
            used.add(bestIdx)
        }
    }

    @Test
    fun dsc0014DetBoxesMatchGolden() {
        check("DSC_0014")
    }

    @Test
    fun dsc0004DetBoxesMatchGolden() {
        check("DSC_0004")
    }
}
