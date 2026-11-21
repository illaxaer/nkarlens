package dev.nkarlens.ocr.rotation

import dev.nkarlens.ocr.BoundingBox
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RotationGateTest {

    private val imgW = 1000
    private val imgH = 1000

    /** Wide text line: w=300 > 1.5h, h=40 < 0.12*imgH. */
    private fun wide(top: Int) = BoundingBox.of(left = 100, top = top, width = 300, height = 40)

    /** Vertical column: h=200 > 1.8w, w=60 < 0.25*imgW. */
    private fun tall(left: Int) = BoundingBox.of(left = left, top = 100, width = 60, height = 200)

    private class FakeProber(private val confByDegrees: Map<Int, Float>) : RotationProber {
        val calls = mutableListOf<Int>()
        val probedBoxes = mutableListOf<BoundingBox>()

        override fun probe(bitmap: android.graphics.Bitmap?, box: BoundingBox, rotationDegrees: Int): Float {
            calls += rotationDegrees
            probedBoxes += box
            return confByDegrees.getValue(rotationDegrees)
        }
    }

    private fun decide(boxes: List<BoundingBox>, prober: RotationProber) =
        RotationGate().decide(boxes, imgW, imgH, prober, bitmap = null)

    @Test
    fun normal_page_zero() {
        val boxes = listOf(wide(100), wide(200), wide(300))
        val prober = FakeProber(mapOf(0 to 80f, 180 to 55f))
        val d = decide(boxes, prober)
        assertEquals(0, d.angle)
        assertEquals(6, prober.calls.size)
        assertTrue(prober.calls.all { it == 0 || it == 180 })
    }

    @Test
    fun sideways_cw() {
        val boxes = listOf(tall(100), tall(200), tall(300), wide(600), wide(700))
        val prober = FakeProber(mapOf(90 to 95f, 270 to 73f))
        val d = decide(boxes, prober)
        assertEquals(90, d.angle)
        assertEquals(95f, d.cwConf, 0f)
        assertEquals(73f, d.ccwConf, 0f)
        assertEquals(6, prober.calls.size)
        assertTrue(prober.calls.all { it == 90 || it == 270 })
    }

    @Test
    fun sideways_ccw() {
        val boxes = listOf(tall(100), tall(200), tall(300), wide(600), wide(700))
        val prober = FakeProber(mapOf(90 to 73f, 270 to 95f))
        assertEquals(270, decide(boxes, prober).angle)
    }

    @Test
    fun sideways_tie_goes_to_cw() {
        val boxes = listOf(tall(100), tall(200))
        val prober = FakeProber(mapOf(90 to 80f, 270 to 80f))
        assertEquals(90, decide(boxes, prober).angle)
    }

    /**
     * Contract test: OcrEngine.probeConfidence returns values on the CtcDecoder 0..100 scale
     * (NOT 0..1). FLIP_MARGIN = 8f is on this same scale. With asis=56 and flip=65 the
     * difference is 9 > 8, so the gate must return angle=180.
     */
    @Test
    fun flip_180_contract_on_0_to_100_scale() {
        val boxes = listOf(wide(100), wide(200), wide(300))
        val prober = FakeProber(mapOf(0 to 56f, 180 to 65f))
        assertEquals(180, decide(boxes, prober).angle)
    }

    @Test
    fun flip_requires_margin_strictly_above_8() {
        val boxes = listOf(wide(100), wide(200), wide(300))
        val prober = FakeProber(mapOf(0 to 56f, 180 to 64f))
        assertEquals(0, decide(boxes, prober).angle)
    }

    @Test
    fun ambiguous_ad_no_flip() {
        val boxes = listOf(wide(100), wide(200), wide(300))
        val prober = FakeProber(mapOf(0 to 56f, 180 to 61f))
        assertEquals(0, decide(boxes, prober).angle)
    }

    @Test
    fun flip_probe_always_runs_on_non_sideways() {
        val boxes = listOf(wide(100), wide(200), wide(300), wide(400), wide(500))
        val prober = FakeProber(mapOf(0 to 90f, 180 to 10f))
        decide(boxes, prober)
        assertEquals(6, prober.calls.size)
    }

    @Test
    fun few_tall_boxes_not_sideways() {
        val boxes = listOf(tall(100)) + (1..9).map { wide(100 + it * 60) }
        val prober = FakeProber(mapOf(0 to 80f, 180 to 55f, 90 to 95f, 270 to 10f))
        val d = decide(boxes, prober)
        assertEquals(0, d.angle)
        assertTrue(prober.calls.all { it == 0 || it == 180 })
    }

    @Test
    fun sliver_counts_for_vote_but_is_not_probed() {
        val sliver = BoundingBox.of(left = 50, top = 0, width = 20, height = 1000)
        val a = BoundingBox.of(left = 100, top = 100, width = 60, height = 150)
        val b = BoundingBox.of(left = 200, top = 100, width = 60, height = 150)
        val boxes = listOf(sliver, a, b, wide(600), wide(700))
        val prober = FakeProber(mapOf(90 to 95f, 270 to 73f))
        val d = decide(boxes, prober)
        assertEquals(3, d.tallCount)
        assertEquals(90, d.angle)
        assertTrue(sliver !in prober.probedBoxes)
        assertTrue(a in prober.probedBoxes && b in prober.probedBoxes)
        assertEquals(4, prober.calls.size)
    }

    @Test
    fun no_boxes_zero_without_probes() {
        val prober = FakeProber(emptyMap())
        val d = decide(emptyList(), prober)
        assertEquals(0, d.angle)
        assertEquals(0, d.tallCount)
        assertTrue(prober.calls.isEmpty())
    }

    @Test
    fun fewer_than_three_wide_boxes_probes_what_exists() {
        val boxes = listOf(wide(100), wide(200))
        val prober = FakeProber(mapOf(0 to 80f, 180 to 55f))
        decide(boxes, prober)
        assertEquals(4, prober.calls.size)
    }
}
