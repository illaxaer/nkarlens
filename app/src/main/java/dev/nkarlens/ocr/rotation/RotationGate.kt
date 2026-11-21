package dev.nkarlens.ocr.rotation

import android.graphics.Bitmap
import dev.nkarlens.ocr.BoundingBox

/**
 * Probes recognition confidence of a box at a given rotation.
 * Scale: 0..100 (CtcDecoder confidence, NOT 0..1).
 * Implemented on top of OcrEngine.probeConfidence; 90 means clockwise.
 */
interface RotationProber {
    fun probe(bitmap: Bitmap?, box: BoundingBox, rotationDegrees: Int): Float
}

data class RotationDecision(
    val angle: Int,
    val tallCount: Int,
    val tallShare: Float,
    val asisConf: Float,
    val flipConf: Float,
    val cwConf: Float,
    val ccwConf: Float,
)

/**
 * Decides whether a page is sideways (90/270) or upside down (180) from detected boxes.
 * Pure JVM logic: the bitmap is only passed through to the prober.
 */
class RotationGate {

    fun decide(
        boxes: List<BoundingBox>,
        imgW: Int,
        imgH: Int,
        prober: RotationProber,
        bitmap: Bitmap?,
    ): RotationDecision {
        val tall = boxes.filter { isTall(it, imgW) }
        val tallShare = if (boxes.isEmpty()) 0f else tall.size.toFloat() / boxes.size

        if (tall.size >= MIN_TALL && tallShare >= TALL_SHARE) {
            val aspectOk = tall.filter { it.height > 2f * it.width && it.height < 40f * it.width }
            val probeBoxes = (aspectOk.ifEmpty { tall }).sortedByDescending { it.width * it.height }.take(PROBE_TOP)
            val cwConf = meanProbe(probeBoxes, bitmap, prober, 90)
            val ccwConf = meanProbe(probeBoxes, bitmap, prober, 270)
            val angle = if (cwConf >= ccwConf) 90 else 270
            return RotationDecision(angle, tall.size, tallShare, 0f, 0f, cwConf, ccwConf)
        }

        val wide = boxes.filter { it.width > WIDE_W_OVER_H * it.height && it.height < WIDE_H_FRAC * imgH }
        val probeBoxes = wide.sortedByDescending { it.width * it.height }.take(PROBE_TOP)
        val asisConf = meanProbe(probeBoxes, bitmap, prober, 0)
        val flipConf = meanProbe(probeBoxes, bitmap, prober, 180)
        val angle = if (probeBoxes.isNotEmpty() && flipConf > asisConf + FLIP_MARGIN) 180 else 0
        return RotationDecision(angle, tall.size, tallShare, asisConf, flipConf, 0f, 0f)
    }

    private fun meanProbe(
        boxes: List<BoundingBox>,
        bitmap: Bitmap?,
        prober: RotationProber,
        rotationDegrees: Int,
    ): Float {
        if (boxes.isEmpty()) return 0f
        return boxes.sumOf { prober.probe(bitmap, it, rotationDegrees).toDouble() }.toFloat() / boxes.size
    }

    companion object {
        const val TALL_H_OVER_W = 1.8f
        const val TALL_W_FRAC = 0.25f
        const val MIN_TALL = 2
        const val TALL_SHARE = 0.25f

        fun isTall(box: BoundingBox, imgW: Int): Boolean =
            box.height > TALL_H_OVER_W * box.width && box.width < TALL_W_FRAC * imgW
        const val PROBE_TOP = 3
        // FLIP_MARGIN is on the 0..100 CtcDecoder confidence scale (OcrEngine.probeConfidence).
        // A flip is accepted only when flipConf exceeds asisConf by strictly more than this.
        const val FLIP_MARGIN = 8f
        const val WIDE_W_OVER_H = 1.5f
        const val WIDE_H_FRAC = 0.12f
    }
}
