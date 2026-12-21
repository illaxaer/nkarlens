package dev.nkarlens.perspective

import dev.nkarlens.ocr.BoundingBox
import dev.nkarlens.ocr.TextComponent
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class LayoutTransformTest {
    private fun component() = TextComponent(
        bbox = BoundingBox(10, 20, 30, 50),
        points = floatArrayOf(10f, 20f, 30f, 50f),
        area = 120,
        meanProb = 0.9f,
    )

    @Test fun zeroDegreesReturnsSameCoordinates() {
        val out = LayoutTransform.rotate(listOf(BoundingBox(10, 20, 30, 50)), listOf(component()), 100, 200, 0)
        assertEquals(BoundingBox(10, 20, 30, 50), out.boxes.single())
        assertArrayEquals(floatArrayOf(10f, 20f, 30f, 50f), out.components.single().points, 0f)
    }

    @Test fun rotate90MapsBoxesPointsAndDimensionsClockwise() {
        val out = LayoutTransform.rotate(listOf(BoundingBox(10, 20, 30, 50)), listOf(component()), 100, 200, 90)
        assertEquals(BoundingBox(150, 10, 180, 30), out.boxes.single())
        assertArrayEquals(floatArrayOf(180f, 10f, 150f, 30f), out.components.single().points, 0f)
        assertEquals(120, out.components.single().area)
    }

    @Test fun rotate180MapsBoxesAndPoints() {
        val out = LayoutTransform.rotate(listOf(BoundingBox(10, 20, 30, 50)), listOf(component()), 100, 200, 180)
        assertEquals(BoundingBox(70, 150, 90, 180), out.boxes.single())
        assertArrayEquals(floatArrayOf(90f, 180f, 70f, 150f), out.components.single().points, 0f)
    }

    @Test fun rotate270MapsBoxesAndPoints() {
        val out = LayoutTransform.rotate(listOf(BoundingBox(10, 20, 30, 50)), listOf(component()), 100, 200, 270)
        assertEquals(BoundingBox(20, 70, 50, 90), out.boxes.single())
        assertArrayEquals(floatArrayOf(20f, 90f, 50f, 70f), out.components.single().points, 0f)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsUnsupportedAngle() {
        LayoutTransform.rotate(emptyList(), emptyList(), 100, 200, 45)
    }
}
