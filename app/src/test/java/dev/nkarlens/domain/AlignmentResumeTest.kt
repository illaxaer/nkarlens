package dev.nkarlens.domain

import dev.nkarlens.ocr.BoundingBox
import org.junit.Assert.assertEquals
import org.junit.Test

class AlignmentResumeTest {
    private fun block(id: Int, translation: String) = TranslatedBlock(
        id = id,
        originalText = "text $id",
        translation = translation,
        confidence = 90,
        bbox = BoundingBox(0, id * 20, 100, id * 20 + 20),
        strategy = BlockStrategy.NMT_ONLY,
    )

    @Test fun blankBlocksResumeTranslationOnly() {
        val plan = AlignmentResume.plan(
            blocks = listOf(block(0, "готово"), block(1, ""), block(2, "  ")),
            ocrInProgress = false,
        )
        assertEquals(AlignmentResumeAction.FINISH_TRANSLATION, plan.action)
        assertEquals(setOf(1, 2), plan.translationIds)
    }

    @Test fun fullyTranslatedBlocksNeedNoResume() {
        val plan = AlignmentResume.plan(
            blocks = listOf(block(0, "готово")),
            ocrInProgress = false,
        )
        assertEquals(AlignmentResumeAction.NONE, plan.action)
        assertEquals(emptySet<Int>(), plan.translationIds)
    }

    @Test fun emptyBlocksRestartOcrOnlyWhenOcrWasRunning() {
        val restart = AlignmentResume.plan(emptyList(), ocrInProgress = true)
        assertEquals(AlignmentResumeAction.RESTART_OCR, restart.action)
        assertEquals(emptySet<Int>(), restart.translationIds)

        val none = AlignmentResume.plan(emptyList(), ocrInProgress = false)
        assertEquals(AlignmentResumeAction.NONE, none.action)
    }
}
