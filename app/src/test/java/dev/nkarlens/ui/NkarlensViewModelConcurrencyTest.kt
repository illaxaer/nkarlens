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
            val bodies = CountDownLatch(3)
            val analysisStarted = CountDownLatch(1)
            val analysis = coordinator.launchAnalysis {
                analysisStarted.countDown()
                try { delay(60_000) } finally { bodies.countDown() }
            }
            assertTrue("analysis body never started", analysisStarted.await(5, TimeUnit.SECONDS))
            val retranslateStarted = CountDownLatch(1)
            val retranslate = coordinator.launchRetranslate {
                retranslateStarted.countDown()
                try { delay(60_000) } finally { bodies.countDown() }
            }
            assertTrue("retranslate body never started", retranslateStarted.await(5, TimeUnit.SECONDS))
            val installStarted = CountDownLatch(1)
            val install = coordinator.launchInstall {
                installStarted.countDown()
                try { delay(60_000) } finally { bodies.countDown() }
            }
            assertTrue("install body never started", installStarted.await(5, TimeUnit.SECONDS))
            val jobs = listOf(analysis, retranslate, install)
            coordinator.clear()
            coordinator.joinAll()
            assertTrue("joinAll() must leave every launched job cancelled", jobs.all { it.isCancelled })
            assertTrue("joinAll() must wait for every job body to finish", bodies.count == 0L)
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
