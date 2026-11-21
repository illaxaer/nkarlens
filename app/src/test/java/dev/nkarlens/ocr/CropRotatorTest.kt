package dev.nkarlens.ocr

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Test

/**
 * Verifies CropRotator pixel placement.
 *
 * Context: probeConfidence rotates the crop by an explicit rotationDegrees before
 * calling RecPreprocess.preprocessLine(autoRotate = false). The autoRotate=false
 * suppression of the built-in tall-crop auto-rotate is critical to avoid
 * double-rotation; that behavior is covered by integration / on-device tests.
 * This file locks down the pixel-level rotation math itself.
 */
class CropRotatorTest {

    /** 2x3 source (w=2, h=3):
     *  [a, b]
     *  [c, d]
     *  [e, f]
     */
    private val src2x3 = intArrayOf(
        0xA, 0xB,   // row 0
        0xC, 0xD,   // row 1
        0xE, 0xF,   // row 2
    )

    @Test
    fun zeroDegreesIsIdentity() {
        val (px, w, h) = CropRotator.rotate(src2x3, 2, 3, 0)
        assertEquals(2, w)
        assertEquals(3, h)
        // Identity should return the same array (no copy).
        assertSame(src2x3, px)
    }

    @Test
    fun ninetyCW_2x3_to_3x2() {
        // 90° CW: source (x, y) -> dest (h-1-y, x).
        // Source (w=2, h=3) -> Dest (w=3, h=2).
        // Mapping:
        //   (0,0)=A -> (2, 0)
        //   (1,0)=B -> (2, 1)
        //   (0,1)=C -> (1, 0)
        //   (1,1)=D -> (1, 1)
        //   (0,2)=E -> (0, 0)
        //   (1,2)=F -> (0, 1)
        // Dest (3x2):
        //   [E, C, A]
        //   [F, D, B]
        val (px, w, h) = CropRotator.rotate(src2x3, 2, 3, 90)
        assertEquals(3, w)
        assertEquals(2, h)
        assertArrayEquals(
            intArrayOf(0xE, 0xC, 0xA, 0xF, 0xD, 0xB),
            px,
        )
    }

    @Test
    fun ninetyCW_3x2_to_2x3() {
        // 3x2 source (w=3, h=2):
        //   [a, b, c]
        //   [d, e, f]
        val src3x2 = intArrayOf(0xA, 0xB, 0xC, 0xD, 0xE, 0xF)
        // 90° CW -> (w=2, h=3):
        //   [d, a]
        //   [e, b]
        //   [f, c]
        val (px, w, h) = CropRotator.rotate(src3x2, 3, 2, 90)
        assertEquals(2, w)
        assertEquals(3, h)
        assertArrayEquals(
            intArrayOf(0xD, 0xA, 0xE, 0xB, 0xF, 0xC),
            px,
        )
    }

    @Test
    fun oneEightySameDims() {
        // 180°: source (x, y) -> dest (w-1-x, h-1-y). Dims unchanged.
        val (px, w, h) = CropRotator.rotate(src2x3, 2, 3, 180)
        assertEquals(2, w)
        assertEquals(3, h)
        // Source:
        //   [A, B]
        //   [C, D]
        //   [E, F]
        // Dest (rotated 180°):
        //   [F, E]
        //   [D, C]
        //   [B, A]
        assertArrayEquals(
            intArrayOf(0xF, 0xE, 0xD, 0xC, 0xB, 0xA),
            px,
        )
    }

    @Test
    fun twoSeventyCW_isNinetyCCW() {
        // 270° CW: source (x, y) -> dest (y, w-1-x).
        // Source 2x3 -> Dest 3x2.
        val (px, w, h) = CropRotator.rotate(src2x3, 2, 3, 270)
        assertEquals(3, w)
        assertEquals(2, h)
        // Mapping:
        //   (0,0)=A -> (0, 1)
        //   (1,0)=B -> (0, 0)
        //   (0,1)=C -> (1, 1)
        //   (1,1)=D -> (1, 0)
        //   (0,2)=E -> (2, 1)
        //   (1,2)=F -> (2, 0)
        // Dest (3x2):
        //   [B, D, F]
        //   [A, C, E]
        assertArrayEquals(
            intArrayOf(0xB, 0xD, 0xF, 0xA, 0xC, 0xE),
            px,
        )
    }

    @Test
    fun fourNinetiesIsIdentity() {
        // 90° four times = 360° = identity.
        var (px, w, h) = CropRotator.rotate(src2x3, 2, 3, 90)
        repeat(3) {
            val r = CropRotator.rotate(px, w, h, 90)
            px = r.first; w = r.second; h = r.third
        }
        assertEquals(2, w)
        assertEquals(3, h)
        assertArrayEquals(src2x3, px)
    }

    @Test
    fun invalidDegreesThrows() {
        // Optional but specified: require() validation.
        assertThrows(IllegalArgumentException::class.java) {
            CropRotator.rotate(src2x3, 2, 3, 45)
        }
        assertThrows(IllegalArgumentException::class.java) {
            CropRotator.rotate(src2x3, 2, 3, 360)
        }
        assertThrows(IllegalArgumentException::class.java) {
            CropRotator.rotate(src2x3, 2, 3, -90)
        }
    }

    @Test
    fun singlePixelCropIsStable() {
        val px = intArrayOf(0x42)
        for (deg in intArrayOf(0, 90, 180, 270)) {
            val (r, w, h) = CropRotator.rotate(px, 1, 1, deg)
            assertEquals(1, w)
            assertEquals(1, h)
            assertArrayEquals(px, r)
        }
    }
}
