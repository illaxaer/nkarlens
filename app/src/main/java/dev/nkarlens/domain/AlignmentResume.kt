package dev.nkarlens.domain

enum class AlignmentResumeAction { NONE, FINISH_TRANSLATION, RESTART_OCR }

data class AlignmentResumePlan(
    val action: AlignmentResumeAction,
    val translationIds: Set<Int> = emptySet(),
)

/**
 * Decides how to restore background work after the user cancels an in-flight
 * perspective Apply by tapping «Выровнять» again (variant B). Apply cancels
 * the previous OCR/translation job before rectifying, so reopening the editor
 * must finish interrupted translation or restart OCR instead of leaving the
 * photo with blank cards and a false «Готово» status.
 */
object AlignmentResume {
    fun plan(blocks: List<TranslatedBlock>, ocrInProgress: Boolean): AlignmentResumePlan {
        val blankIds = blocks.filter { it.translation.isBlank() }.map { it.id }.toSet()
        if (blankIds.isNotEmpty()) {
            return AlignmentResumePlan(AlignmentResumeAction.FINISH_TRANSLATION, blankIds)
        }
        if (blocks.isEmpty() && ocrInProgress) {
            return AlignmentResumePlan(AlignmentResumeAction.RESTART_OCR)
        }
        return AlignmentResumePlan(AlignmentResumeAction.NONE)
    }
}
