package dev.nkarlens.ui

import dev.nkarlens.ocr.BoundingBox
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Pins the FIT/FILL geometry of [CoordinateMapper]: FIT scales with `min` (whole image visible,
 * letterbox bars), FILL scales with `max` (image covers the view, negative crop offsets).
 *
 * The plan's Task 1 examples quote scale 2/3 with offset ±53.33 — those values are what the
 * formulas yield for a 640×480 / 480×640 image mapped into a 320×320 view, so they are asserted
 * against that view. The plan's literal 320×200 view yields different (formula-correct) values,
 * asserted alongside.
 */
class CoordinateMapperTest {

    private val delta = 0.01f

    // (a) fit uses `min` and centers with letterbox bars.

    @Test
    fun fitOfLandscapeIntoWideViewUsesMinScale() {
        val t = CoordinateMapper.fitTransform(imageW = 640, imageH = 480, viewW = 320, viewH = 200)
        assertEquals(200f / 480f, t.scale, delta) // min(320/640, 200/480)
        assertEquals(26.67f, t.dx, delta)         // (320 − 640·scale)/2 — pillarbox bars
        assertEquals(0f, t.dy, delta)             // height fills the view exactly
    }

    @Test
    fun fitGivesPlanValuesOfScaleHalfAndDx40() {
        // Plan-quoted values: fit 640×480 → 400×240 gives scale 0.5, dx 40, dy 0.
        val t = CoordinateMapper.fitTransform(imageW = 640, imageH = 480, viewW = 400, viewH = 240)
        assertEquals(0.5f, t.scale, delta)
        assertEquals(40f, t.dx, delta)
        assertEquals(0f, t.dy, delta)
    }

    // (b) fill uses `max` and crops with a negative offset.

    @Test
    fun fillOfLandscapeIntoWideViewUsesMaxScale() {
        val t = CoordinateMapper.fillTransform(imageW = 640, imageH = 480, viewW = 320, viewH = 200)
        assertEquals(0.5f, t.scale, delta)  // max(320/640, 200/480)
        assertEquals(0f, t.dx, delta)
        assertEquals(-20f, t.dy, delta)     // (200 − 480·0.5)/2 — top/bottom cropped
    }

    @Test
    fun fillOfPortraitImageGivesPlanValuesOfScaleTwoThirdsAndDyNegative() {
        // Plan-quoted values: fill 480×640 → 320×320 gives scale 0.666…, dx 0, dy −53.33.
        val t = CoordinateMapper.fillTransform(imageW = 480, imageH = 640, viewW = 320, viewH = 320)
        assertEquals(2f / 3f, t.scale, delta)
        assertEquals(0f, t.dx, delta)
        assertEquals(-53.33f, t.dy, delta)
    }

    // (c) fill with the portrait image under a landscape view: the offset moves to x.

    @Test
    fun fillOfPortraitImageIntoLandscapeViewCropsHorizontally() {
        val t = CoordinateMapper.fillTransform(imageW = 480, imageH = 640, viewW = 200, viewH = 320)
        assertEquals(0.5f, t.scale, delta) // max(200/480, 320/640)
        assertEquals(-20f, t.dx, delta)
        assertEquals(0f, t.dy, delta)
    }

    @Test
    fun fillOfLandscapeImageGivesPlanValuesOfScaleTwoThirdsAndDxNegative() {
        // Plan-quoted values: fill 640×480 → 320×320 gives scale 0.666…, dx −53.33, dy 0.
        val t = CoordinateMapper.fillTransform(imageW = 640, imageH = 480, viewW = 320, viewH = 320)
        assertEquals(2f / 3f, t.scale, delta)
        assertEquals(-53.33f, t.dx, delta)
        assertEquals(0f, t.dy, delta)
    }

    // (d) mapBox transforms all four edges: left = 100·0.666… − 53.33 = 13.33.

    @Test
    fun mapBoxMapsAllFourEdgesThroughFillTransform() {
        val t = CoordinateMapper.fillTransform(imageW = 640, imageH = 480, viewW = 320, viewH = 320)
        val mapped = t.mapBox(BoundingBox.of(100, 50, 200, 100)) // box (100,50)–(300,150)
        assertEquals(100f * 2f / 3f - 53.33f, mapped.left, delta)
        assertEquals(50f * 2f / 3f, mapped.top, delta)
        assertEquals(300f * 2f / 3f - 53.33f, mapped.right, delta)
        assertEquals(150f * 2f / 3f, mapped.bottom, delta)
    }

    // (e) unmapPoint inverts mapPoint for both transforms.

    @Test
    fun unmapPointInvertsMapPointForBothTransforms() {
        val fit = CoordinateMapper.fitTransform(imageW = 640, imageH = 480, viewW = 320, viewH = 200)
        val fill = CoordinateMapper.fillTransform(imageW = 640, imageH = 480, viewW = 320, viewH = 320)
        val points = listOf(0f to 0f, 137.5f to 91.25f, 640f to 480f)
        for (t in listOf(fit, fill)) {
            for ((x, y) in points) {
                val (mx, my) = t.mapPoint(x, y)
                val (ux, uy) = t.unmapPoint(mx, my)
                assertEquals(x, ux, delta)
                assertEquals(y, uy, delta)
            }
        }
    }

    // (f) view == image size → identity.

    @Test
    fun viewSameSizeAsImageGivesIdentityForFitAndFill() {
        for (t in listOf(
            CoordinateMapper.fitTransform(640, 480, 640, 480),
            CoordinateMapper.fillTransform(640, 480, 640, 480),
        )) {
            assertEquals(1f, t.scale, delta)
            assertEquals(0f, t.dx, delta)
            assertEquals(0f, t.dy, delta)
        }
    }

    // (g) coverTop: `max` scale, centered dx, top-pinned dy = 0.

    @Test
    fun coverTopOfPortraitFillsWidthAndKeepsTopEdge() {
        val t = CoordinateMapper.coverTopTransform(480, 640, 320, 200)
        assertEquals(2f / 3f, t.scale, delta) // max(320/480, 200/640)
        assertEquals(0f, t.dx, delta)
        assertEquals(0f, t.dy, delta)
    }

    @Test
    fun coverTopOfLandscapeFillsHeightAndCropsBottom() {
        val t = CoordinateMapper.coverTopTransform(640, 480, 320, 200)
        assertEquals(0.5f, t.scale, delta) // max(320/640, 200/480)
        assertEquals(0f, t.dx, delta)
        assertEquals(0f, t.dy, delta) // centre-fill would give dy = -20
    }

    @Test
    fun coverTopOfNarrowImageCentresHorizontally() {
        val t = CoordinateMapper.coverTopTransform(200, 400, 320, 200)
        assertEquals(1.6f, t.scale, delta)
        assertEquals(0f, t.dx, delta)
        assertEquals(0f, t.dy, delta)
    }
}
