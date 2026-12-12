package dev.nkarlens.ui

import dev.nkarlens.domain.BlockStrategy
import dev.nkarlens.domain.TranslatedBlock

enum class AccurateButtonState { HIDDEN, DISABLED, ENABLED }

/**
 * Pure state logic for the manual «Точнее» button, kept free of Android
 * imports so it can be tested on the JVM. Any NMT-translated block offers a
 * more accurate re-run, including blocks whose fast path used the engine
 * default beam (beamUsed == 0). An in-flight pass or a retranslation disables
 * it, and a finished accurate pass hides it.
 */
fun accurateButtonState(
    block: TranslatedBlock,
    translatingIds: Set<Int>,
    accurateBlockId: Int?,
): AccurateButtonState = when {
    block.id == accurateBlockId -> AccurateButtonState.DISABLED
    block.id in translatingIds -> AccurateButtonState.DISABLED
    block.accuratePass -> AccurateButtonState.HIDDEN
    block.strategy != BlockStrategy.NMT_ONLY &&
        block.strategy != BlockStrategy.PROTECT_AND_NMT -> AccurateButtonState.DISABLED
    block.translation.isBlank() -> AccurateButtonState.DISABLED
    else -> AccurateButtonState.ENABLED
}
