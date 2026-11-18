package dev.nkarlens.ui

import dev.nkarlens.domain.BlockStrategy
import dev.nkarlens.domain.TranslatedBlock
import dev.nkarlens.domain.UiState
import dev.nkarlens.ocr.BoundingBox
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Pins the ViewModel `setLensMode` contract through its JVM-testable pieces
 * (same seam as JobCoordinator in NkarlensViewModelConcurrencyTest — the
 * ViewModel itself needs an Application, so it stays off the JVM):
 * - [LensMode.apply] is the state transform setLensMode applies to UiState;
 * - [JobCoordinator.launchLens]/[cancelLens] is the in-flight lens-work hook
 *   setLensMode(false) cancels through.
 */
class NkarlensLensModeTest {

    private fun listState() = UiState(
        image = null,
        blocks = listOf(
            TranslatedBlock(
                id = 0,
                originalText = "Բարև",
                translation = "Привет",
                confidence = 90,
                bbox = BoundingBox(0, 0, 10, 10),
                strategy = BlockStrategy.NMT_ONLY,
            ),
        ),
        error = "старая ошибка",
    )

    @Test
    fun activatingLensSetsLensActiveAndClearsError() {
        val state = listState()
        assertFalse("list mode must start with lensActive = false", state.lensActive)

        val activated = LensMode.apply(state, active = true)

        assertTrue("setLensMode(true) must set lensActive", activated.lensActive)
        assertNull("setLensMode(true) must clear error", activated.error)
    }

    @Test
    fun deactivatingLensClearsLensActiveAndError() {
        val activated = LensMode.apply(listState(), active = true)

        val deactivated = LensMode.apply(activated, active = false)

        assertFalse("setLensMode(false) must clear lensActive", deactivated.lensActive)
        assertNull("setLensMode(false) must clear error", deactivated.error)
    }

    @Test
    fun togglingDoesNotTouchListState() {
        val state = listState()
        val block = state.blocks.single()

        val activated = LensMode.apply(state, active = true)
        val deactivated = LensMode.apply(activated, active = false)

        assertSame("toggling must not touch image of the list state", state.image, deactivated.image)
        assertSame("toggling must not touch blocks of the list state", state.blocks, deactivated.blocks)
        assertSame("toggling must not mutate the block itself", block, deactivated.blocks.single())
        assertTrue("list state must survive the round trip", deactivated.blocks.single().translation == "Привет")
    }

    @Test
    fun deactivateCancelsInFlightLensWork() = runBlocking {
        val scope = CoroutineScope(Dispatchers.Default + Job())
        val coordinator = JobCoordinator(scope)
        val started = CountDownLatch(1)
        val lensJob = coordinator.launchLens {
            started.countDown()
            delay(60_000)
        }
        assertTrue("lens body never started", started.await(5, TimeUnit.SECONDS))
        assertTrue(lensJob.isActive)

        // setLensMode(false) runs this through the ViewModel.
        coordinator.cancelLens()
        lensJob.join()
        assertTrue("deactivating must cancel in-flight lens work", lensJob.isCancelled)
        assertFalse(coordinator.isAnalyzing)

        scope.cancel()
    }

    @Test
    fun relaunchingLensReplacesPreviousWork() = runBlocking {
        val scope = CoroutineScope(Dispatchers.Default + Job())
        val coordinator = JobCoordinator(scope)
        val first = coordinator.launchLens { delay(60_000) }
        val second = coordinator.launchLens { delay(60_000) }

        first.join()
        assertTrue("a new lens launch must cancel the previous one", first.isCancelled)
        assertTrue(second.isActive)
        assertNotSame("the coordinator must track the latest lens job", first, second)

        coordinator.cancelLens()
        second.join()
        scope.cancel()
    }
}
