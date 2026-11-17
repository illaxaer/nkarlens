package dev.nkarlens.ui

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * NkarlensViewModel owns its three jobs and the cleared flag through JobCoordinator; these tests
 * pin that contract on the coordinator, which is the part testable on the JVM.
 */
class NkarlensViewModelConcurrencyTest {

    private fun newScope() = CoroutineScope(Dispatchers.Default + Job())

    @Test
    fun installDuringTranslationCancelsOrQueues() = runBlocking {
        val scope = newScope()
        val coordinator = JobCoordinator(scope)
        val translating = CountDownLatch(1)
        val retranslate = coordinator.launchRetranslate {
            translating.countDown()
            delay(60_000)
        }
        assertTrue("retranslate never started", translating.await(5, TimeUnit.SECONDS))
        assertTrue(retranslate.isActive)

        val install = coordinator.launchInstall { delay(60_000) }
        retranslate.join()
        assertTrue("install must cancel an in-flight retranslate", retranslate.isCancelled)
        assertTrue(install.isActive)

        coordinator.cancelAll()
        install.join()
        scope.cancel()
    }

    @Test
    fun rapidOnClearedJoinsJobs() = runBlocking {
        val scope = newScope()
        val coordinator = JobCoordinator(scope)
        repeat(20) {
            coordinator.launchAnalysis { delay(60_000) }
            coordinator.launchRetranslate { delay(60_000) }
            coordinator.launchInstall { delay(60_000) }
            coordinator.clear()
            coordinator.joinAll()
            assertTrue(coordinator.isCleared)
        }
        scope.cancel()
    }

    @Test
    fun clearIsIdempotent() = runBlocking {
        val coordinator = JobCoordinator(newScope())
        coordinator.clear()
        coordinator.clear()
        assertTrue(coordinator.isCleared)
    }
}
