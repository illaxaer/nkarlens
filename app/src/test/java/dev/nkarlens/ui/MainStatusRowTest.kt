package dev.nkarlens.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pins the status-row decision rules for the main screen (review fix round,
 * 2026-12-03): a per-card pass must not show full-pass counts, an in-flight
 * «Точнее» pass must not claim Done, and a 0-block no-text outcome keeps the
 * Retry affordance.
 */
class MainStatusRowTest {

    private fun input(
        busy: Boolean = false,
        selectivePass: Boolean = false,
        translatingIds: Set<Int> = emptySet(),
        accurateBlockId: Int? = null,
        blockCount: Int = 0,
        error: String? = null,
        hasImage: Boolean = true,
        noText: Boolean = false,
    ) = MainStatusRow.Input(
        busy = busy,
        selectivePass = selectivePass,
        translatingIds = translatingIds,
        accurateBlockId = accurateBlockId,
        blockCount = blockCount,
        error = error,
        hasImage = hasImage,
        noText = noText,
    )

    @Test fun fullPassShowsDoneOfTotalWhileBlocksFinish() {
        val out = MainStatusRow.of(input(busy = true, translatingIds = setOf(1, 2), blockCount = 10))
        assertEquals(MainStatusText.FullPass(done = 8, total = 10), out.text)
        assertFalse(out.done)
        assertFalse(out.retryVisible)
    }

    @Test fun fullPassCountsFromZeroWhenAllBlocksInFlight() {
        val out = MainStatusRow.of(input(busy = true, translatingIds = (1..10).toSet(), blockCount = 10))
        assertEquals(MainStatusText.FullPass(done = 0, total = 10), out.text)
    }

    @Test fun singleBlockRetryShowsPerCardInsteadOfFullPassCounts() {
        val out = MainStatusRow.of(
            input(busy = true, selectivePass = true, translatingIds = setOf(7), blockCount = 10),
        )
        assertEquals(MainStatusText.PerCard, out.text)
        assertFalse(out.done)
    }

    @Test fun editCommitSelectivePassShowsPerCard() {
        val out = MainStatusRow.of(
            input(busy = true, selectivePass = true, translatingIds = setOf(2, 5), blockCount = 10),
        )
        assertEquals(MainStatusText.PerCard, out.text)
    }

    @Test fun selectivePassWithoutInFlightIdsFallsBackToStateStatus() {
        // Between the last card finishing and busy=false there is no per-card
        // work left to describe; the row falls back to state.status.
        val out = MainStatusRow.of(input(busy = true, selectivePass = true, translatingIds = emptySet(), blockCount = 10))
        assertEquals(MainStatusText.FromState, out.text)
    }

    @Test fun accuratePassShowsPerCardAndHidesDoneDot() {
        val out = MainStatusRow.of(input(busy = false, accurateBlockId = 3, blockCount = 10))
        assertEquals(MainStatusText.PerCard, out.text)
        assertFalse("an in-flight «Точнее» pass must not show the done dot", out.done)
    }

    @Test fun accurateDuringFullPassKeepsFullPassCounts() {
        val out = MainStatusRow.of(
            input(busy = true, translatingIds = setOf(1, 2), accurateBlockId = 5, blockCount = 10),
        )
        assertEquals(MainStatusText.FullPass(done = 8, total = 10), out.text)
    }

    @Test fun settledShowsDoneWithDotAndNoRetry() {
        val out = MainStatusRow.of(input(busy = false, blockCount = 4))
        assertEquals(MainStatusText.Done(blockCount = 4), out.text)
        assertTrue(out.done)
        assertFalse(out.retryVisible)
    }

    @Test fun zeroBlockWithoutNoTextDoesNotOfferRetry() {
        val out = MainStatusRow.of(input(busy = false, blockCount = 0, error = null))
        assertEquals(MainStatusText.FromState, out.text)
        assertFalse(out.done)
        assertFalse(out.retryVisible)
    }

    @Test fun noTextOutcomeOffersRetry() {
        val out = MainStatusRow.of(input(busy = false, blockCount = 0, noText = true))
        assertEquals(MainStatusText.FromState, out.text)
        assertFalse(out.done)
        assertTrue("a no-text result must let the user retry", out.retryVisible)
    }

    @Test fun noTextWithoutImageDoesNotOfferRetry() {
        val out = MainStatusRow.of(input(busy = false, blockCount = 0, noText = true, hasImage = false))
        assertFalse(out.retryVisible)
    }

    @Test fun errorOffersRetry() {
        val out = MainStatusRow.of(input(busy = false, blockCount = 3, error = "translate"))
        assertEquals(MainStatusText.FromState, out.text)
        assertTrue(out.retryVisible)
        assertFalse(out.done)
    }

    @Test fun emptyStateShowsNothing() {
        val out = MainStatusRow.of(input(hasImage = false))
        assertEquals(MainStatusText.FromState, out.text)
        assertFalse(out.done)
        assertFalse(out.retryVisible)
    }

    @Test fun ocrPhaseFallsBackToStateStatus() {
        val out = MainStatusRow.of(input(busy = true, translatingIds = emptySet(), blockCount = 0))
        assertEquals(MainStatusText.FromState, out.text)
        assertFalse(out.done)
    }
}
