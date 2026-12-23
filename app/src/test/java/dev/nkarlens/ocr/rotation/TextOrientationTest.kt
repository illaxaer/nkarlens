package dev.nkarlens.ocr.rotation

import dev.nkarlens.ocr.BoundingBox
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
                prober = { _, rot -> if (rot == angle) 90f else 5f },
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
            prober = { _, _ -> 30f },
        )
        assertEquals(0, d.rotationDegrees)
        assertEquals(30f, d.score, 0.01f)
    }

    @Test fun ambiguousMarginFallsBackToZero() = runBlocking {
        val d = TextOrientation.decide(
            listOf(BoundingBox(10, 10, 200, 40)),
            listOf(comp(10, 10, 200, 40)),
            500, 500,
            prober = { _, rot -> when (rot) { 180 -> 70f; 0 -> 65f; else -> 5f } },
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
                if (box in mainBoxes && rot == 90) 88f else 5f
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
            prober = { _, _ -> calls++; 0f },
        )
        assertEquals(5, d.probeBoxes)
        assertEquals(20, d.probeCount)
        assertEquals(20, calls)
    }

    @Test fun fallsBackToBoxesWhenComponentsEmpty() = runBlocking {
        val box = BoundingBox(10, 10, 300, 50)
        val d = TextOrientation.decide(
            listOf(box), emptyList(), 500, 500,
            prober = { _, rot -> if (rot == 180) 80f else 0f },
        )
        assertEquals(180, d.rotationDegrees)
        assertEquals(1, d.probeBoxes)
        assertEquals(0, d.selectedComponents)
    }

    @Test fun emptyInputsReturnZeroWithoutProbes() = runBlocking {
        var calls = 0
        val d = TextOrientation.decide(emptyList(), emptyList(), 500, 500, prober = { _, _ -> calls++; 90f })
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
                90f
            }
        }
        job.join()
        assertEquals("cancellation must stop before the next probe", 1, calls)
        assertTrue(job.isCancelled)
    }
}
