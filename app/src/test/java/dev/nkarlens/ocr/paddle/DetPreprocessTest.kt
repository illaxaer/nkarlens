package dev.nkarlens.ocr.paddle

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DetPreprocessTest {

    private fun solid(w: Int, h: Int, argb: Int): IntArray = IntArray(w * h) { argb }

    @Test
    fun downscale4096x2304At960Gives960x544() {
        val px = solid(4096, 2304, 0xFF808080.toInt())
        val t = DetPreprocess.preprocess(px, 4096, 2304, 960)
        assertEquals(960, t.width)
        assertEquals(544, t.height)
        assertEquals(3 * 960 * 544, t.data.size)
    }

    @Test
    fun downscale1280x720At960Gives960x544() {
        val px = solid(1280, 720, 0xFF808080.toInt())
        val t = DetPreprocess.preprocess(px, 1280, 720, 960)
        assertEquals(960, t.width)
        assertEquals(544, t.height)
    }

    @Test
    fun identityWhenAlreadyMultipleOf32AndWithinTarget() {
        val px = solid(64, 64, 0xFFABCDEF.toInt())
        val t = DetPreprocess.preprocess(px, 64, 64, 960)
        assertEquals(64, t.width)
        assertEquals(64, t.height)
    }

    @Test
    fun identityPixelsExactWhenNoResample() {
        // 64x64 needs no stage: no downscale (<= 960), no min-side upscale
        // (>= 30), no letterbox (ratio 1 <= 8, h > 30), no stretch (multiple
        // of 32). So every output float must equal the direct per-pixel
        // normalization of the input -- any accidental interpolation or
        // channel swap breaks this test. Expected values are recomputed
        // here from the pipeline constants, not from production code.
        val w = 64; val h = 64
        val px = IntArray(w * h) { i ->
            if ((i % w + i / w) % 2 == 0) 0xFF102030.toInt() else 0xFFF0E0D0.toInt()
        }
        val t = DetPreprocess.preprocess(px, w, h, 960)
        assertEquals(w, t.width)
        assertEquals(h, t.height)
        val means = floatArrayOf(0.406f, 0.456f, 0.485f) // B, G, R
        val stds = floatArrayOf(0.225f, 0.224f, 0.229f)
        val channelFromArgb = intArrayOf(2, 1, 0)      // data ch0=B, ch1=G, ch2=R
        for (i in 0 until w * h) {
            val p = px[i]
            val src = intArrayOf((p shr 16) and 0xFF, (p shr 8) and 0xFF, p and 0xFF) // r, g, b
            for (c in 0..2) {
                val v = src[channelFromArgb[c]] / 255f
                val expected = (v - means[c]) / stds[c]
                assertEquals("pixel $i channel $c", expected, t.data[c * w * h + i], 0.0f)
            }
        }
    }

    @Test
    fun knownPixelMapsToKnownFloat() {
        val px = IntArray(32 * 32) { 0xFF000000.toInt() }
        px[0] = 0xFFFF0000.toInt() // A=FF, R=FF, G=00, B=00
        val t = DetPreprocess.preprocess(px, 32, 32, 960)
        assertEquals(32, t.width)
        assertEquals(32, t.height)
        val plane = 32 * 32
        // BGR: channel 0 = B <- source B (0) -> (0/255 - 0.406)/0.225
        assertEquals(-1.804f, t.data[0 * plane + 0], 0.02f)
        // channel 2 = R <- source R (255) -> (1.0 - 0.485)/0.229
        assertEquals(2.249f, t.data[2 * plane + 0], 0.02f)
    }

    @Test
    fun chwLayoutIndexing() {
        val px = IntArray(32 * 32) { 0xFF000000.toInt() }
        px[5] = 0xFF00FF00.toInt() // green at (x=5,y=0)
        val t = DetPreprocess.preprocess(px, 32, 32, 960)
        val plane = 32 * 32
        // green: R=0,G=255,B=0 -> BGR ch1 (G) high
        assertTrue(t.data[1 * plane + 5] > 2.0f)
        assertTrue(t.data[0 * plane + 5] < -1.0f)
    }

    @Test
    fun minSideLenUpscaleAndLetterbox() {
        val px = solid(24, 12, 0xFF808080.toInt())
        val t = DetPreprocess.preprocess(px, 24, 12, 960)
        assertEquals(64, t.width)
        assertEquals(32, t.height)
    }

    @Test
    fun letterboxStrip() {
        val px = solid(960, 100, 0xFF808080.toInt())
        val t = DetPreprocess.preprocess(px, 960, 100, 960)
        assertEquals(960, t.width)
        assertEquals(128, t.height)
    }
}
