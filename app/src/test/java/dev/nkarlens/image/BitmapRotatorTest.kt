package dev.nkarlens.image

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * F7: tests exercise the production [BitmapRotator.normalizeDegrees] directly
 * (replaces the old tautological tests that duplicated the normalization formula).
 */
class BitmapRotatorTest {

    @Test
    fun zero_stays_zero() {
        assertEquals(0, BitmapRotator.normalizeDegrees(0))
    }

    @Test
    fun three_sixty_normalizes_to_zero() {
        assertEquals(0, BitmapRotator.normalizeDegrees(360))
    }

    @Test
    fun ninety_stays_ninety() {
        assertEquals(90, BitmapRotator.normalizeDegrees(90))
    }

    @Test
    fun negative_ninety_normalizes_to_270() {
        assertEquals(270, BitmapRotator.normalizeDegrees(-90))
    }

    @Test
    fun four_fifty_normalizes_to_ninety() {
        assertEquals(90, BitmapRotator.normalizeDegrees(450))
    }

    @Test(expected = IllegalArgumentException::class)
    fun forty_five_throws() {
        BitmapRotator.normalizeDegrees(45)
    }
}
