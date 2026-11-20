package dev.nkarlens.ocr.paddle

import kotlin.math.roundToInt

class CtcDecoder(private val dict: List<String>) {

    data class Decoded(val text: String, val confidence: Int)

    /**
     * Greedy CTC collapse over per-timestep class probabilities.
     *
     * `logits` keeps the plan's interface name, but the values are expected to be
     * POST-SOFTMAX PROBABILITIES, as emitted by the shipped Calfa tiny rec.onnx
     * (its rows sum to 1): argmax indices pick characters, the argmax values
     * average into the confidence. Passing raw logits from a different model
     * would silently produce garbage confidence, not a crash.
     *
     * Layout: `timesteps` rows of `dict.size + 2` columns ([blank]=0, dict
     * entries, [space]); repeated indices collapse, blanks drop.
     */
    fun decode(logits: FloatArray, timesteps: Int): Decoded {
        val numClasses = dict.size + 2
        if (timesteps <= 0 || numClasses <= 2 || logits.isEmpty()) {
            return Decoded("", 0)
        }
        val steps = minOf(timesteps, logits.size / numClasses)
        if (steps <= 0) return Decoded("", 0)

        val best = IntArray(steps)
        val maxProb = FloatArray(steps)
        for (t in 0 until steps) {
            val base = t * numClasses
            var argmax = 0
            var maxv = logits[base]
            for (c in 1 until numClasses) {
                val v = logits[base + c]
                if (v > maxv) {
                    maxv = v
                    argmax = c
                }
            }
            best[t] = argmax
            maxProb[t] = maxv
        }

        val nonBlankIndices = (0 until steps).filter { best[it] != 0 }
        if (nonBlankIndices.isEmpty()) return Decoded("", 0)
        val mean = nonBlankIndices.map { maxProb[it] }.average().toFloat()
        val confidence = (mean * 100f).roundToInt()

        val chars = StringBuilder()
        var previous = -1
        for (idx in best) {
            if (idx != 0 && idx != previous) {
                val ch = if (idx <= dict.size) dict[idx - 1] else " "
                chars.append(ch)
            }
            previous = idx
        }
        return Decoded(chars.toString(), confidence)
    }
}
