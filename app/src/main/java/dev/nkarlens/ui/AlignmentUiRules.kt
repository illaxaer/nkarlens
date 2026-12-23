package dev.nkarlens.ui

object AlignmentUiRules {
    fun canOpenAlign(
        hasImage: Boolean,
        alignmentReady: Boolean,
        lensActive: Boolean,
        editActive: Boolean,
        alignmentActive: Boolean,
    ): Boolean = hasImage && alignmentReady && !lensActive && !editActive && !alignmentActive

    fun canResetAlignment(
        applied: Boolean,
        lensActive: Boolean,
        editActive: Boolean,
        alignmentActive: Boolean,
        alignmentBusy: Boolean,
    ): Boolean = applied && !lensActive && !editActive && !alignmentActive && !alignmentBusy
}
