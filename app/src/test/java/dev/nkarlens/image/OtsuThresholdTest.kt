package dev.nkarlens.image

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OtsuThresholdTest {

    @Test
    fun emptyHistogramReturnsDefault() {
        assertEquals(127, OtsuThreshold.compute(IntArray(256), 0))
    }

    @Test
    fun uniformImageReturnsDefault() {
        val histogram = IntArray(256).apply { this[128] = 100 }
        assertEquals(127, OtsuThreshold.compute(histogram, 100))
    }

    @Test
    fun bimodalHistogramSeparatesPeaks() {
        val histogram = IntArray(256).apply {
            this[30] = 50
            this[220] = 50
        }

        val threshold = OtsuThreshold.compute(histogram, 100)

        assertTrue("threshold=$threshold", threshold in 30..219)
    }

    @Test
    fun darkAndBrightPixelsAreSeparated() {
        val histogram = IntArray(256).apply {
            this[10] = 90
            this[200] = 10
        }

        val threshold = OtsuThreshold.compute(histogram, 100)

        assertTrue("threshold=$threshold", threshold in 10..199)
    }
}
