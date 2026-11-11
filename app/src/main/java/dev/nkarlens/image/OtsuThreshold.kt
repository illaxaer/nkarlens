package dev.nkarlens.image

/**
 * Otsu's method over a 256-bin luminance histogram. Pure Kotlin, no OpenCV.
 */
object OtsuThreshold {

    fun compute(histogram: IntArray, total: Int): Int {
        require(histogram.size == 256) { "Expected a 256-bin histogram" }
        if (total <= 0) return 127

        var sum = 0.0
        for (value in 0..255) {
            sum += value.toDouble() * histogram[value]
        }

        var sumBackground = 0.0
        var backgroundWeight = 0
        var bestVariance = -1.0
        var bestThreshold = 127

        for (threshold in 0..255) {
            backgroundWeight += histogram[threshold]
            if (backgroundWeight == 0) continue

            val foregroundWeight = total - backgroundWeight
            if (foregroundWeight == 0) break

            sumBackground += threshold.toDouble() * histogram[threshold]
            val backgroundMean = sumBackground / backgroundWeight
            val foregroundMean = (sum - sumBackground) / foregroundWeight
            val delta = backgroundMean - foregroundMean
            val variance = backgroundWeight.toDouble() * foregroundWeight * delta * delta

            if (variance > bestVariance) {
                bestVariance = variance
                bestThreshold = threshold
            }
        }

        return bestThreshold
    }
}
