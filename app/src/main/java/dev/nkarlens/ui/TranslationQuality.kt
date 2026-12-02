package dev.nkarlens.ui

/**
 * Shared constants for the user-facing translation-quality section.
 *
 * Beam 0 means the hybrid selector picks a beam per block; 1/2/4/8 force a
 * fixed beam. The numeric hybrid settings apply to the hybrid selector.
 */
object TranslationQuality {

    val BEAM_VALUES = intArrayOf(0, 1, 2, 4, 8)

    fun beamIndex(value: Int): Int = BEAM_VALUES.indexOf(value).coerceAtLeast(0)

    fun clampMinWords(value: Int): Int = value.coerceIn(1, 20)

    fun clampConfidence(value: Int): Int = value.coerceIn(0, 100)
}
