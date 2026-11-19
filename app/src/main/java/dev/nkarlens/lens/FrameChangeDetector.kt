package dev.nkarlens.lens

import kotlin.math.abs

/**
 * Decides whether a luminance grid of block means (16×12 cells, each in 0..1)
 * differs enough from the last accepted grid to justify re-running OCR.
 *
 * Comparison is cell-wise: the grid is significantly changed when any cell's
 * absolute difference from the last accepted cell exceeds [threshold]. The
 * incoming grid is stored only when accepted, so rejected frames keep being
 * compared against the last accepted grid. Pure Kotlin, no Android; the grid
 * is computed by the caller.
 */
class FrameChangeDetector(private val threshold: Double = 0.04) {

    private var lastAccepted: DoubleArray? = null

    fun hasChanged(grid: DoubleArray): Boolean {
        val last = lastAccepted
        return last == null || grid.size != last.size ||
            grid.indices.any { abs(grid[it] - last[it]) > threshold }
    }

    fun commit(grid: DoubleArray) {
        lastAccepted = grid.copyOf()
    }

    fun isSignificantlyChanged(grid: DoubleArray): Boolean =
        hasChanged(grid).also { if (it) commit(grid) }
}
