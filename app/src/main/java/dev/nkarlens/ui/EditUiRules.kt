package dev.nkarlens.ui

object EditUiRules {
    /**
     * Frame editing is a manual selector a user can use even when the main OCR
     * found zero blocks: «+ рамка» + «распознать заново» can re-run OCR on a
     * chosen crop. Gate only on a ready photo and free foreground; background
     * translation is allowed (entering cancels the selective pass and resumes
     * blanks on commit/cancel).
     */
    fun canOpenFrames(
        hasImage: Boolean,
        alignmentReady: Boolean,
        lensActive: Boolean,
        alignmentActive: Boolean,
        alignmentBusy: Boolean,
        busy: Boolean,
        translating: Boolean,
    ): Boolean =
        hasImage &&
            alignmentReady &&
            !lensActive &&
            !alignmentActive &&
            !alignmentBusy &&
            (!busy || translating)
}
