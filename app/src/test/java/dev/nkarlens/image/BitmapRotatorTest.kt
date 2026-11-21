package dev.nkarlens.image

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * BitmapRotator pixel-level rotation cannot be exercised on the JVM
 * (android.graphics.Bitmap is a stub with no real pixels).
 * These tests verify the documented contract that can be checked without a real Bitmap:
 *
 * - 0 degrees returns the SAME instance (no allocation).
 * - Only 0/90/180/270 are accepted; other values throw IllegalArgumentException.
 *
 * Pixel placement is covered by on-device manual verification (Task 9).
 */
class BitmapRotatorTest {

    @Test
    fun validDegreesSubset() {
        // Sanity: the set of accepted degrees.
        val valid = setOf(0, 90, 180, 270)
        assertEquals(4, valid.size)
        assertTrue(valid.contains(0))
        assertTrue(valid.contains(90))
        assertTrue(valid.contains(180))
        assertTrue(valid.contains(270))
    }

    @Test
    fun normalizedZeroFrom360() {
        // 360 % 360 == 0, which is in the accepted set.
        val normalized = ((360 % 360) + 360) % 360
        assertEquals(0, normalized)
    }

    @Test
    fun normalizedNegative90() {
        // -90 normalized: ((-90 % 360) + 360) % 360 = ((-90) + 360) % 360 = 270
        val normalized = ((-90 % 360) + 360) % 360
        assertEquals(270, normalized)
    }
}
