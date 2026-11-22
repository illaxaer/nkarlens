package dev.nkarlens.ui

import dev.nkarlens.ocr.BoundingBox
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BlockHitTesterTest {

    private fun box(id: Int, l: Int, t: Int, r: Int, b: Int) =
        id to BoundingBox(l, t, r, b)

    @Test
    fun `point inside single box returns its id`() {
        val boxes = listOf(box(7, 10, 10, 100, 100))
        assertEquals(7, BlockHitTester.blockAt(boxes, 50f, 50f))
    }

    @Test
    fun `nested boxes smaller wins`() {
        val boxes = listOf(
            box(1, 0, 0, 200, 200),
            box(2, 50, 50, 150, 150),
        )
        assertEquals(2, BlockHitTester.blockAt(boxes, 100f, 100f))
    }

    @Test
    fun `point outside all boxes returns null`() {
        val boxes = listOf(box(1, 10, 10, 100, 100))
        assertNull(BlockHitTester.blockAt(boxes, 5f, 5f))
    }

    @Test
    fun `point on shared edge of equal boxes returns first`() {
        val boxes = listOf(
            box(3, 0, 0, 100, 100),
            box(4, 100, 0, 200, 100),
        )
        assertEquals(3, BlockHitTester.blockAt(boxes, 100f, 50f))
    }
}
