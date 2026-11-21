package dev.nkarlens.ocr.paddle

import dev.nkarlens.ocr.BoundingBox
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/**
 * Golden checks of the same-row merge against the desktop reference
 * (merge_sweep.merge_boxes with v_min=0.6, gap_k=1.0, hr_max=1.6, max_h_frac=0.12).
 *
 * Fixtures live in /mnt/temp/opencode/ocr-tuning/merge-fixtures and are generated
 * by make_merge_fixtures.py from the @2000 det cache; they are absent on other
 * machines, so the golden tests skip there. Coordinates are in the 4096-cap space,
 * so the reference image height is 4096.
 */
class BoxMergerTest {

    private val fixtures = File("/mnt/temp/opencode/ocr-tuning/merge-fixtures")
    private val imgSide = 4096
    private val tolerance = 2

    private fun readBoxes(file: File): List<BoundingBox> {
        val nums = Regex("-?\\d+").findAll(file.readText()).map { it.value.toInt() }.toList()
        return nums.chunked(4).map { BoundingBox(it[0], it[1], it[2], it[3]) }
    }

    private fun raw(stem: String): List<BoundingBox> {
        val f = File(fixtures, "$stem.raw.json")
        assumeTrue("raw fixture for $stem is not present under $fixtures", f.isFile)
        return readBoxes(f)
    }

    private fun merged(stem: String): List<BoundingBox> {
        val f = File(fixtures, "$stem.merged.json")
        assumeTrue("merged fixture for $stem is not present under $fixtures", f.isFile)
        return readBoxes(f)
    }

    private fun assertSameBoxes(stem: String, expected: List<BoundingBox>, actual: List<BoundingBox>) {
        assertEquals("$stem: box count", expected.size, actual.size)
        val used = mutableSetOf<Int>()
        for (e in expected) {
            var bestIdx = -1
            var bestDiff = Int.MAX_VALUE
            for (i in actual.indices) {
                if (i in used) continue
                val a = actual[i]
                val d = maxOf(
                    kotlin.math.abs(e.left - a.left),
                    kotlin.math.abs(e.top - a.top),
                    kotlin.math.abs(e.right - a.right),
                    kotlin.math.abs(e.bottom - a.bottom),
                )
                if (d < bestDiff) {
                    bestDiff = d
                    bestIdx = i
                }
            }
            assertTrue(
                "$stem: expected box $e has no unmatched result within $tolerance px",
                bestIdx >= 0 && bestDiff <= tolerance,
            )
            used.add(bestIdx)
        }
    }

    @Test
    fun test_slogan_row_merges() {
        val result = BoxMerger.merge(raw("DSC_00105-960"), imgSide, imgSide)
        val expected = merged("DSC_00105-960")

        assertEquals(3, result.size)
        assertSameBoxes("DSC_00105-960", expected, result)

        val row1 = result.single { kotlin.math.abs(it.left - 384) <= tolerance }
        assertTrue(kotlin.math.abs(row1.right - 2864) <= tolerance)
    }

    @Test
    fun test_slogan_rows_stay_separate_at_2000() {
        val result = BoxMerger.merge(raw("DSC_00105"), imgSide, imgSide)

        assertEquals(3, result.size)
        val row1Center = (1787 + 1974) / 2
        val row2Center = (2007 + 2207) / 2
        for (box in result) {
            assertFalse(
                "box $box spans both slogan rows",
                box.top <= row1Center && box.bottom >= row2Center,
            )
        }
    }

    @Test
    fun test_thermal_blob_not_merged() {
        val input = raw("DSC_0004")
        val result = BoxMerger.merge(input, imgSide, imgSide)

        val blobs = input.filter { it.height > 0.12f * imgSide }
        assertTrue("fixture should contain thermal blobs", blobs.isNotEmpty())
        for (blob in blobs) {
            assertTrue("blob $blob must stay unchanged", blob in result)
        }
        assertSameBoxes("DSC_0004", merged("DSC_0004"), result)
    }

    @Test
    fun test_receipt_columns_not_fused() {
        val result = BoxMerger.merge(raw("DSC_0031"), imgSide, imgSide)
        assertSameBoxes("DSC_0031", merged("DSC_0031"), result)
    }

    @Test
    fun test_fragment_overlap_auto_merges() {
        val a = BoundingBox(100, 200, 300, 300)
        val b = BoundingBox(290, 205, 500, 305)

        val result = BoxMerger.merge(listOf(a, b), imgSide, imgSide)

        assertEquals(listOf(BoundingBox(100, 200, 500, 305)), result)
    }

    @Test
    fun test_tall_and_short_do_not_merge() {
        val short = BoundingBox(100, 100, 200, 200)
        val tall = BoundingBox(300, 100, 400, 270)

        val result = BoxMerger.merge(listOf(short, tall), imgSide, imgSide)

        assertEquals(listOf(short, tall), result)
    }

    @Test
    fun test_output_order_follows_first_representative() {
        val far = BoundingBox(100, 1000, 200, 1100)
        val a = BoundingBox(100, 200, 300, 300)
        val b = BoundingBox(320, 200, 500, 300)

        val result = BoxMerger.merge(listOf(far, a, b), imgSide, imgSide)

        assertEquals(listOf(far, BoundingBox(100, 200, 500, 300)), result)
    }
}
