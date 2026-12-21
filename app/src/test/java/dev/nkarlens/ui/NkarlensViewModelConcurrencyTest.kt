package dev.nkarlens.ui

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.assertFalse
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
        repeat(20) {
            // Fresh coordinator per iteration: clear() must not leak state between rounds.
            val coordinator = JobCoordinator(scope)
            // Bodies stay alive in their finally until the test releases them, so a no-op or
            // partial joinAll() cannot pass. Await() suspends rather than blocking a pool thread.
            val release = CompletableDeferred<Unit>()
            val bodies = CountDownLatch(3)
            val inFinally = CountDownLatch(3)
            val analysisStarted = CountDownLatch(1)
            val analysis = coordinator.launchAnalysis {
                analysisStarted.countDown()
                try {
                    delay(60_000)
                } finally {
                    inFinally.countDown()
                    withContext(NonCancellable) { release.await() }
                    bodies.countDown()
                }
            }
            assertTrue("analysis body never started", analysisStarted.await(5, TimeUnit.SECONDS))
            val retranslateStarted = CountDownLatch(1)
            val retranslate = coordinator.launchRetranslate {
                retranslateStarted.countDown()
                try {
                    delay(60_000)
                } finally {
                    inFinally.countDown()
                    withContext(NonCancellable) { release.await() }
                    bodies.countDown()
                }
            }
            assertTrue("retranslate body never started", retranslateStarted.await(5, TimeUnit.SECONDS))
            val installStarted = CountDownLatch(1)
            val install = coordinator.launchInstall {
                installStarted.countDown()
                try {
                    delay(60_000)
                } finally {
                    inFinally.countDown()
                    withContext(NonCancellable) { release.await() }
                    bodies.countDown()
                }
            }
            assertTrue("install body never started", installStarted.await(5, TimeUnit.SECONDS))
            val jobs = listOf(analysis, retranslate, install)

            // Run clear()+joinAll() off the test thread so it genuinely attempts the join
            // while the bodies are still held; a no-op joinAll() would finish immediately.
            val joinStarted = CountDownLatch(1)
            val clearJob = async(Dispatchers.IO) {
                coordinator.clear()
                joinStarted.countDown()
                coordinator.joinAll()
            }
            assertTrue("clear()+joinAll() never started", joinStarted.await(5, TimeUnit.SECONDS))
            assertTrue("bodies never reached the held finally", inFinally.await(5, TimeUnit.SECONDS))
            assertTrue("bodies drain before release", bodies.count > 0L)
            // All bodies are provably alive and held; a correct joinAll() cannot return yet.
            assertTrue("joinAll() returned before the job bodies finished", !clearJob.isCompleted)
            release.complete(Unit)
            clearJob.await()
            assertTrue("clearJob must finish", clearJob.isCompleted)
            assertTrue("joinAll() must wait for every job body to finish", bodies.count == 0L)
            assertTrue("joinAll() must leave every launched job cancelled", jobs.all { it.isCancelled })
        }
        scope.cancel()
    }

    @Test
    fun clearJoinsAllOutstandingTapJobs() = runBlocking {
        val scope = newScope()
        val coordinator = JobCoordinator(scope)
        val release = CompletableDeferred<Unit>()
        val started = CountDownLatch(2)
        val bodies = CountDownLatch(2)
        val jobs = (1..2).map {
            coordinator.launchTap {
                started.countDown()
                try {
                    delay(60_000)
                } finally {
                    withContext(NonCancellable) { release.await() }
                    bodies.countDown()
                }
            }
        }
        assertTrue("tap bodies never started", started.await(5, TimeUnit.SECONDS))

        val joinStarted = CountDownLatch(1)
        val clearJob = async(Dispatchers.IO) {
            coordinator.clear()
            joinStarted.countDown()
            coordinator.joinAll()
        }
        assertTrue("clear()+joinAll() never started", joinStarted.await(5, TimeUnit.SECONDS))
        assertTrue("joinAll() returned before tap bodies finished", !clearJob.isCompleted)

        release.complete(Unit)
        clearJob.await()
        assertTrue("joinAll() must wait for every tap body", bodies.count == 0L)
        assertTrue("clear() must cancel every tap job", jobs.all { it.isCancelled })
        scope.cancel()
    }

    @Test
    fun isAnalyzingReflectsLaunchState() = runBlocking {
        val scope = newScope()
        val coordinator = JobCoordinator(scope)
        assertFalse("fresh coordinator must not be analyzing", coordinator.isAnalyzing)
        val job = coordinator.launchAnalysis { delay(60_000) }
        assertTrue("launchAnalysis must flip isAnalyzing to true", coordinator.isAnalyzing)
        job.cancel()
        job.join()
        assertFalse("isAnalyzing must return to false after the job completes", coordinator.isAnalyzing)
        scope.cancel()
    }

    @Test
    fun clearIsIdempotent() = runBlocking {
        val scope = newScope()
        val coordinator = JobCoordinator(scope)
        val started = CountDownLatch(1)
        val job = coordinator.launchAnalysis {
            started.countDown()
            delay(60_000)
        }
        assertTrue("analysis body never started", started.await(5, TimeUnit.SECONDS))
        coordinator.clear()
        assertTrue("first clear must cancel the live job", job.isCancelled)
        assertTrue("first clear must set the cleared flag", coordinator.isCleared)
        assertFalse("isAnalyzing must be false after the first clear", coordinator.isAnalyzing)
        // A second clear must not throw, resurrect the job, or flip the flag back.
        coordinator.clear()
        coordinator.clear()
        assertTrue("cleared flag must stay set", coordinator.isCleared)
        assertTrue("the job must stay cancelled after repeated clears", job.isCancelled)
        assertFalse("isAnalyzing must stay false after repeated clears", coordinator.isAnalyzing)
        scope.cancel()
    }

    @Test
    fun launchEditCancelsPreviousEdit() = runBlocking {
        val scope = newScope()
        val coordinator = JobCoordinator(scope)
        val firstStarted = CountDownLatch(1)
        val first = coordinator.launchEdit {
            firstStarted.countDown()
            delay(60_000)
        }
        assertTrue("first edit body never started", firstStarted.await(5, TimeUnit.SECONDS))
        val second = coordinator.launchEdit { delay(60_000) }
        first.join()
        assertTrue("launchEdit must cancel the previous edit job", first.isCancelled)
        assertTrue("the new edit job must stay active", second.isActive)
        coordinator.cancelAll()
        second.join()
        scope.cancel()
    }

    @Test
    fun launchAnalysisCancelsEdit() = runBlocking {
        val scope = newScope()
        val coordinator = JobCoordinator(scope)
        val editStarted = CountDownLatch(1)
        val edit = coordinator.launchEdit {
            editStarted.countDown()
            delay(60_000)
        }
        assertTrue("edit body never started", editStarted.await(5, TimeUnit.SECONDS))
        val analysis = coordinator.launchAnalysis { delay(60_000) }
        edit.join()
        assertTrue("launchAnalysis must cancel an in-flight edit job", edit.isCancelled)
        assertTrue("the analysis job must stay active", analysis.isActive)
        coordinator.cancelAll()
        analysis.join()
        scope.cancel()
    }

    @Test
    fun cancelEditCancels() = runBlocking {
        val scope = newScope()
        val coordinator = JobCoordinator(scope)
        val editStarted = CountDownLatch(1)
        val edit = coordinator.launchEdit {
            editStarted.countDown()
            delay(60_000)
        }
        assertTrue("edit body never started", editStarted.await(5, TimeUnit.SECONDS))
        coordinator.cancelEdit()
        edit.join()
        assertTrue("cancelEdit must cancel the live edit job", edit.isCancelled)
        scope.cancel()
    }

    @Test
    fun cancelRetranslateCancels() = runBlocking {
        val scope = newScope()
        val coordinator = JobCoordinator(scope)
        val started = CountDownLatch(1)
        val job = coordinator.launchRetranslate {
            started.countDown()
            delay(60_000)
        }
        assertTrue("retranslate body never started", started.await(5, TimeUnit.SECONDS))
        coordinator.cancelRetranslate()
        job.join()
        assertTrue("cancelRetranslate must cancel the live retranslate job", job.isCancelled)
        scope.cancel()
    }

    @Test
    fun clearJoinsEditJobToo() = runBlocking {
        val scope = newScope()
        val coordinator = JobCoordinator(scope)
        val release = CompletableDeferred<Unit>()
        val inFinally = CountDownLatch(1)
        val editStarted = CountDownLatch(1)
        val edit = coordinator.launchEdit {
            editStarted.countDown()
            try {
                delay(60_000)
            } finally {
                inFinally.countDown()
                withContext(NonCancellable) { release.await() }
            }
        }
        assertTrue("edit body never started", editStarted.await(5, TimeUnit.SECONDS))
        val joinStarted = CountDownLatch(1)
        val clearJob = async(Dispatchers.IO) {
            coordinator.clear()
            joinStarted.countDown()
            coordinator.joinAll()
        }
        assertTrue("clear()+joinAll() never started", joinStarted.await(5, TimeUnit.SECONDS))
        assertTrue("edit body never reached the held finally", inFinally.await(5, TimeUnit.SECONDS))
        assertTrue("joinAll() returned before the edit body finished", !clearJob.isCompleted)
        assertTrue("clear must cancel the edit job", edit.isCancelled)
        release.complete(Unit)
        clearJob.await()
        scope.cancel()
    }

    @Test
    fun accurateCancelledByRetranslate() = runBlocking {
        val scope = newScope()
        val coordinator = JobCoordinator(scope)
        val started = CountDownLatch(1)
        val accurate = coordinator.launchAccurate {
            started.countDown()
            delay(60_000)
        }
        assertTrue(started.await(5, TimeUnit.SECONDS))
        coordinator.launchRetranslate { }
        accurate.join()
        assertTrue(accurate.isCancelled)
        coordinator.cancelAll()
        scope.cancel()
    }

    @Test
    fun cancelRetranslateCancelsAccurate() = runBlocking {
        val scope = newScope()
        val coordinator = JobCoordinator(scope)
        val started = CountDownLatch(1)
        val accurate = coordinator.launchAccurate {
            started.countDown()
            delay(60_000)
        }
        assertTrue(started.await(5, TimeUnit.SECONDS))
        coordinator.cancelRetranslate()
        accurate.join()
        assertTrue(accurate.isCancelled)
        scope.cancel()
    }

    @Test
    fun launchAccurateReplacesPrevious() = runBlocking {
        val scope = newScope()
        val coordinator = JobCoordinator(scope)
        val started = CountDownLatch(1)
        val first = coordinator.launchAccurate {
            started.countDown()
            delay(60_000)
        }
        assertTrue(started.await(5, TimeUnit.SECONDS))
        coordinator.launchAccurate { }
        first.join()
        assertTrue(first.isCancelled)
        coordinator.cancelAll()
        scope.cancel()
    }

    @Test
    fun cancelTapCancelsInFlightTaps() = runBlocking {
        val scope = newScope()
        val coordinator = JobCoordinator(scope)
        val started = CountDownLatch(1)
        val job = coordinator.launchTap {
            started.countDown()
            delay(60_000)
        }
        assertTrue("tap body never started", started.await(5, TimeUnit.SECONDS))

        coordinator.cancelTap()
        job.join()

        assertTrue("cancelTap must cancel in-flight taps", job.isCancelled)
        scope.cancel()
    }

    @Test
    fun analysisCancelsAccurate() = runBlocking {
        val scope = newScope()
        val coordinator = JobCoordinator(scope)
        val started = CountDownLatch(1)
        val accurate = coordinator.launchAccurate {
            started.countDown()
            delay(60_000)
        }
        assertTrue(started.await(5, TimeUnit.SECONDS))
        coordinator.launchAnalysis { }
        accurate.join()
        assertTrue(accurate.isCancelled)
        coordinator.cancelAll()
        scope.cancel()
    }

    @Test
    fun applyAlignmentAnalysisCancelsInFlightTranslation() = runBlocking {
        val scope = newScope()
        val coordinator = JobCoordinator(scope)
        val started = CountDownLatch(1)
        val translation = coordinator.launchRetranslate {
            started.countDown()
            delay(60_000)
        }
        assertTrue("translation never started", started.await(5, TimeUnit.SECONDS))
        val applied = coordinator.launchAnalysis { delay(60_000) }
        translation.join()
        assertTrue("Apply analysis must cancel old translation", translation.isCancelled)
        assertTrue(applied.isActive)
        coordinator.cancelAll()
        applied.join()
        scope.cancel()
    }
}
