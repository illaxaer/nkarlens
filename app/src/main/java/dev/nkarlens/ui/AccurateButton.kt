package dev.nkarlens.ui

import dev.nkarlens.domain.TranslatedBlock

enum class AccurateButtonState { HIDDEN, DISABLED, ENABLED }

/**
 * Pure state logic for the manual «Точнее» button, kept free of Android
 * imports so it can be tested on the JVM. Fast hybrid blocks (beam 1..3)
 * offer a more accurate re-run; an in-flight accurate pass or a
 * retranslation disables it, and a finished accurate pass hides it.
 */
fun accurateButtonState(
    block: TranslatedBlock,
    translatingIds: Set<Int>,
    accurateBlockId: Int?,
): AccurateButtonState = when {
    block.id == accurateBlockId -> AccurateButtonState.DISABLED
    block.id in translatingIds -> AccurateButtonState.DISABLED
    block.beamUsed > 3 -> AccurateButtonState.HIDDEN
    block.beamUsed !in 1..3 -> AccurateButtonState.DISABLED
    else -> AccurateButtonState.ENABLED
}
