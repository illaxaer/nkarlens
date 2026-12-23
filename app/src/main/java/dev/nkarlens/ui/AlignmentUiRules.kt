package dev.nkarlens.ui

object AlignmentUiRules {
    fun canOpenAlign(
        hasImage: Boolean,
        alignmentReady: Boolean,
        lensActive: Boolean,
        editActive: Boolean,
        alignmentActive: Boolean,
    ): Boolean = hasImage && alignmentReady && !lensActive && !editActive && !alignmentActive

    fun canChooseNewPhoto(
        lensActive: Boolean,
        editActive: Boolean,
        alignmentActive: Boolean,
        alignmentBusy: Boolean,
    ): Boolean = !lensActive && !editActive && !alignmentActive && !alignmentBusy

    fun canResetAlignment(
        applied: Boolean,
        lensActive: Boolean,
        editActive: Boolean,
        alignmentActive: Boolean,
        alignmentBusy: Boolean,
    ): Boolean = applied && !lensActive && !editActive && !alignmentActive && !alignmentBusy
}
