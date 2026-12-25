package dev.nkarlens.ocr.rotation

import dev.nkarlens.ocr.BoundingBox
import dev.nkarlens.ocr.OcrProbe
import dev.nkarlens.ocr.TextComponent
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TextOrientationTest {
    private fun comp(l: Int, t: Int, r: Int, b: Int, area: Int = 1000) =
        TextComponent(BoundingBox(l, t, r, b), FloatArray(0), area, 0.95f)

    @Test fun selectsClearRotationForEachCandidate() = runBlocking {
        for (angle in listOf(0, 90, 180, 270)) {
            val d = TextOrientation.decide(
                boxes = listOf(BoundingBox(100, 100, 300, 130)),
                components = listOf(comp(100, 100, 300, 130)),
                imageW = 1000, imageH = 1000,
                prober = { _, rot -> if (rot == angle) OcrProbe(90f, 8) else OcrProbe(5f, 2) },
            )
            assertEquals(angle, d.rotationDegrees)
            assertEquals(1, d.probeBoxes)
            assertEquals(4, d.probeCount)
            assertEquals(1, d.selectedComponents)
        }
    }

    @Test fun lowScoreFallsBackToZero() = runBlocking {
        val d = TextOrientation.decide(
            listOf(BoundingBox(10, 10, 200, 40)),
            listOf(comp(10, 10, 200, 40)),
            500, 500,
            prober = { _, _ -> OcrProbe(30f, 8) },
        )
        assertEquals(0, d.rotationDegrees)
        assertEquals(30f, d.score, 0.01f)
    }

    @Test fun ambiguousMarginFallsBackToZero() = runBlocking {
        val d = TextOrientation.decide(
            listOf(BoundingBox(10, 10, 200, 40)),
            listOf(comp(10, 10, 200, 40)),
            500, 500,
            prober = { _, rot -> when (rot) { 180 -> OcrProbe(70f, 8); 0 -> OcrProbe(65f, 8); else -> OcrProbe(5f, 8) } },
        )
        assertEquals(0, d.rotationDegrees)
        assertEquals(70f, d.score, 0.01f)
        assertEquals(65f, d.runnerUpScore, 0.01f)
    }

    @Test fun usesDominantClusterAndLayoutBoxes() = runBlocking {
        val mainComponents = listOf(
            comp(10, 100, 300, 130), comp(10, 140, 300, 170), comp(10, 180, 300, 210),
        )
        val noise = comp(700, 700, 760, 730)
        val mainBoxes = listOf(
            BoundingBox(8, 98, 304, 132), BoundingBox(8, 138, 304, 172), BoundingBox(8, 178, 304, 212),
        )
        val noiseBox = BoundingBox(698, 698, 762, 732)
        val captured = mutableListOf<BoundingBox>()
        val d = TextOrientation.decide(
            mainBoxes + noiseBox, mainComponents + noise, 1000, 1000,
            prober = { box, rot ->
                captured += box
                if (box in mainBoxes && rot == 90) OcrProbe(88f, 8) else OcrProbe(5f, 8)
            },
        )
        assertEquals(90, d.rotationDegrees)
        assertEquals(3, d.selectedComponents)
        assertEquals("all probes must use matched layout boxes",
            captured.toSet(), mainBoxes.toSet())
    }

    @Test fun limitsToFiveBoxesAndReportsProbeCount() = runBlocking {
        val comps = (0 until 7).map { i -> comp(10, 10 + i * 40, 300, 35 + i * 40) }
        val boxes = comps.map { BoundingBox(it.bbox.left - 2, it.bbox.top - 2, it.bbox.right + 2, it.bbox.bottom + 2) }
        var calls = 0
        val d = TextOrientation.decide(
            boxes, comps, 500, 500,
            prober = { _, _ -> calls++; OcrProbe(0f, 0) },
        )
        assertEquals(5, d.probeBoxes)
        assertEquals(20, d.probeCount)
        assertEquals(20, calls)
    }

    @Test fun fallsBackToBoxesWhenComponentsEmpty() = runBlocking {
        val box = BoundingBox(10, 10, 300, 50)
        val d = TextOrientation.decide(
            listOf(box), emptyList(), 500, 500,
            prober = { _, rot -> if (rot == 180) OcrProbe(80f, 8) else OcrProbe(0f, 0) },
        )
        assertEquals(180, d.rotationDegrees)
        assertEquals(1, d.probeBoxes)
        assertEquals(0, d.selectedComponents)
    }

    @Test fun emptyInputsReturnZeroWithoutProbes() = runBlocking {
        var calls = 0
        val d = TextOrientation.decide(emptyList(), emptyList(), 500, 500, prober = { _, _ -> calls++; OcrProbe(90f, 8) })
        assertEquals(0, d.rotationDegrees)
        assertEquals(0, d.probeBoxes)
        assertEquals(0, d.probeCount)
        assertEquals(0, calls)
        assertTrue(d.score == 0f)
    }

    @Test fun cancellationStopsFurtherProbes() = runBlocking {
        val comps = listOf(comp(10, 10, 300, 40), comp(10, 60, 300, 90))
        val boxes = comps.map { it.bbox }
        var calls = 0
        lateinit var job: Job
        job = launch {
            TextOrientation.decide(boxes, comps, 500, 500) { _, _ ->
                calls++
                job.cancel()
                OcrProbe(90f, 8)
            }
        }
        job.join()
        assertEquals("cancellation must stop before the next probe", 1, calls)
        assertTrue(job.isCancelled)
    }

    @Test fun ignoresShortGarbageDecodesEvenAtHighConfidence() = runBlocking {
        val boxes = listOf(BoundingBox(10, 10, 300, 40))
        val comps = listOf(comp(10, 10, 300, 40))
        val d = TextOrientation.decide(boxes, comps, 500, 500) { _, rot ->
            when (rot) {
                90 -> OcrProbe(95f, 1) // 1-2 chars are noise, not a line
                else -> OcrProbe(8f, 8)
            }
        }
        assertEquals(0, d.rotationDegrees)
    }

    @Test fun weightsBoxesByRecognizedCharacterCount() = runBlocking {
        val big1 = comp(10, 10, 500, 40)
        val big2 = comp(10, 60, 500, 90)
        val small = comp(10, 110, 160, 140)
        val boxes = listOf(big1.bbox, big2.bbox, small.bbox)
        val d = TextOrientation.decide(boxes, listOf(big1, big2, small), 600, 400) { box, rot ->
            when {
                box != small.bbox && rot == 180 -> OcrProbe(60f, 30)
                box != small.bbox -> OcrProbe(10f, 30)
                rot == 0 -> OcrProbe(90f, 3)
                else -> OcrProbe(10f, 3)
            }
        }
        // Unweighted average would pick 0 (70 vs 43.3); char-weighted picks 180.
        assertEquals(180, d.rotationDegrees)
    }

    @Test fun weightsByCharCountOfEachRotationNotFirstProbe() = runBlocking {
        val big1 = comp(10, 10, 500, 40)
        val big2 = comp(10, 60, 500, 90)
        val small = comp(10, 110, 200, 140)
        val boxes = listOf(big1.bbox, big2.bbox, small.bbox)
        val d = TextOrientation.decide(boxes, listOf(big1, big2, small), 600, 400) { box, rot ->
            when {
                // Both big boxes only decode at 180 (30 chars); at 0 noise (0 chars).
                box != small.bbox && rot == 180 -> OcrProbe(90f, 30)
                box != small.bbox -> OcrProbe(0f, 0)
                // Small box decodes a few chars at 0 with high confidence.
                rot == 0 -> OcrProbe(90f, 3)
                else -> OcrProbe(0f, 0)
            }
        }
        // Weighting both boxes by their first probe (taken at 0) would give the
        // big box weight 1 and let the 3-char box dominate; weighting by the
        // char count at the winning rotation picks 180.
        assertEquals(180, d.rotationDegrees)
    }

    @Test fun filtersNonTextLikeSquareBoxesWhenTextLinesExist() = runBlocking {
        val text = comp(10, 10, 300, 40)
        val qr = comp(400, 10, 500, 110)
        val boxes = listOf(BoundingBox(400, 10, 500, 110), text.bbox)
        val probed = mutableListOf<BoundingBox>()
        val d = TextOrientation.decide(boxes, listOf(qr, text), 600, 300) { box, rot ->
            probed += box
            if (box == text.bbox && rot == 90) OcrProbe(85f, 10) else OcrProbe(5f, 10)
        }
        assertEquals(90, d.rotationDegrees)
        assertTrue("square QR box must not be probed", probed.none { it == BoundingBox(400, 10, 500, 110) })
    }

    @Test fun nonzeroRotationRequiresWiderMarginThanOldThreshold() = runBlocking {
        val boxes = listOf(
            BoundingBox(10, 10, 300, 40),
            BoundingBox(10, 60, 300, 90),
            BoundingBox(10, 110, 300, 140),
        )
        val comps = boxes.map { comp(it.left, it.top, it.right, it.bottom) }
        val d = TextOrientation.decide(boxes, comps, 500, 500) { _, rot ->
            when (rot) {
                180 -> OcrProbe(70f, 10)
                0 -> OcrProbe(60f, 10) // margin 10: enough before, not now
                else -> OcrProbe(5f, 10)
            }
        }
        assertEquals(0, d.rotationDegrees)
        assertEquals(70f, d.score, 0.01f)
    }

    @Test fun nonzeroRotationRequiresConsensusAcrossTopBoxes() = runBlocking {
        val boxes = listOf(
            BoundingBox(10, 10, 300, 40),
            BoundingBox(10, 60, 300, 90),
            BoundingBox(10, 110, 300, 140),
        )
        val comps = boxes.map { comp(it.left, it.top, it.right, it.bottom) }
        val d = TextOrientation.decide(boxes, comps, 500, 500) { box, rot ->
            when {
                // One dominant box prefers 180, the other two prefer 0.
                box == boxes[0] && rot == 180 -> OcrProbe(98f, 40)
                box == boxes[0] -> OcrProbe(5f, 40)
                rot == 0 -> OcrProbe(80f, 10)
                else -> OcrProbe(5f, 10)
            }
        }
        assertEquals(0, d.rotationDegrees)
    }
}
