package dev.nkarlens.ocr.paddle

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RecPreprocessTest {

    @Test
    fun grayLumaConversion() {
        val px = intArrayOf(0xFF6496C8.toInt()) // r=100,g=150,b=200
        val t = RecPreprocess.preprocessLine(px, 1, 1)
        assertNotNull(t)
        t!!
        assertEquals(48, t.width)
        assertEquals(48, t.height)
        val expected = (100 * 299 + 150 * 587 + 200 * 114) / 1000 // 140
        val norm = (expected / 255f - 0.5f) / 0.5f
        assertEquals(norm, t.data[0], 0.02f)
    }

    @Test
    fun widthMath300x60() {
        val px = IntArray(300 * 60) { 0xFF808080.toInt() }
        val t = RecPreprocess.preprocessLine(px, 300, 60)
        assertNotNull(t)
        assertEquals(240, t!!.width)
        assertEquals(48, t.height)
    }

    @Test
    fun widthMath400x50() {
        val px = IntArray(400 * 50) { 0xFF808080.toInt() }
        val t = RecPreprocess.preprocessLine(px, 400, 50)
        assertNotNull(t)
        assertEquals(384, t!!.width)
        assertEquals(48, t.height)
    }

    @Test
    fun tooWideReturnsNull() {
        val px = IntArray(126 * 1) { 0xFF808080.toInt() }
        val t = RecPreprocess.preprocessLine(px, 126, 1)
        assertNull(t)
    }

    @Test
    fun cropAtRightEdgeClamps() {
        val px = IntArray(10 * 10) { 0xFF123456.toInt() }
        // crop starting near right edge, extending beyond
        val c = RecPreprocess.crop(px, 10, 10, 8, 0, 5, 3)
        assertEquals(2 * 3, c.size) // only 2 columns available (8..10)
    }

    @Test
    fun normGray128() {
        val px = intArrayOf(0xFF808080.toInt())
        val t = RecPreprocess.preprocessLine(px, 1, 1)
        assertNotNull(t)
        t!!
        val norm = (128 / 255f - 0.5f) / 0.5f
        assertEquals(norm, t.data[0], 0.02f)
    }

    @Test
    fun threeChannelsReplicated() {
        val px = intArrayOf(0xFF808080.toInt())
        val t = RecPreprocess.preprocessLine(px, 1, 1)
        assertNotNull(t)
        t!!
        val plane = t.width * t.height
        assertEquals(t.data[0], t.data[plane], 0.0001f)
        assertEquals(t.data[0], t.data[2 * plane], 0.0001f)
    }

    @Test
    fun rotateCwSwapsDimensions() {
        // 2 wide x 3 high
        val px = intArrayOf(0, 1, 2, 3, 4, 5)
        val (rot, dims) = RecPreprocess.rotateCw(px, 2, 3)
        assertEquals(3, dims.first)
        assertEquals(2, dims.second)
        assertEquals(6, rot.size)
        // 90 CW of [[0,1],[2,3],[4,5]] = [[4,2,0],[5,3,1]]
        assertEquals(4, rot[0])
        assertEquals(2, rot[1])
        assertEquals(0, rot[2])
        assertEquals(5, rot[3])
        assertEquals(3, rot[4])
        assertEquals(1, rot[5])
    }

    @Test
    fun tallCropIsRotatedInPreprocess() {
        // 4 wide x 8 high -> tall (8 > 4*1.5) -> rotated to 8 wide x 4 high -> targetWidth = ceil(48*8/4)=96
        val px = IntArray(4 * 8) { 0xFF808080.toInt() }
        val t = RecPreprocess.preprocessLine(px, 4, 8)
        assertNotNull(t)
        assertEquals(96, t!!.width)
        assertEquals(48, t.height)
    }

    @Test
    fun emptyInputReturnsNull() {
        assertNull(RecPreprocess.preprocessLine(IntArray(0), 0, 0))
    }
}
