package dev.nkarlens.ui

import dev.nkarlens.domain.TranslatedBlock

enum class AccurateButtonState { HIDDEN, DISABLED, ENABLED }

/**
 * Pure visibility logic for the manual «Точнее» button, kept free of Android
 * imports so it can be tested on the JVM. Only fast hybrid blocks (beam 1..3)
 * offer a more accurate re-run; an in-flight accurate pass disables the button.
 */
fun accurateButtonState(
    block: TranslatedBlock,
    translatingIds: Set<Int>,
    accurateBlockId: Int?,
): AccurateButtonState = when {
    block.id == accurateBlockId -> AccurateButtonState.DISABLED
    block.beamUsed !in 1..3 -> AccurateButtonState.HIDDEN
    block.id in translatingIds -> AccurateButtonState.HIDDEN
    else -> AccurateButtonState.ENABLED
}
