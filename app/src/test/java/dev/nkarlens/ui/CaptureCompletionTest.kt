package dev.nkarlens.ui

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

class CaptureCompletionTest {
    @Test
    fun clearsInFlightAndStateWhenCancelledBeforeStart() = runBlocking {
        val scope = CoroutineScope(Dispatchers.Default + Job())
        val writer = LensStateWriter()
        val token = writer.begin()
        writer.update(token) { it.copy(busy = true, isCapture = true) }
        val inFlight = AtomicBoolean(true)
        val captureJob = AtomicReference<Job?>(null)
        val job = scope.launch(start = CoroutineStart.LAZY) { error("must not run") }
        captureJob.set(job)

        onCaptureJobCompletion(job, token, captureJob, writer) { inFlight.set(false) }
        job.cancel()
        job.join()

        assertFalse("captureInFlight must clear even when the body never starts", inFlight.get())
        assertFalse(writer.current().busy)
        assertFalse(writer.current().isCapture)
        scope.cancel()
    }

    @Test
    fun staleCaptureCompletionCannotClearNewerRequestState() = runBlocking {
        val scope = CoroutineScope(Dispatchers.Default + Job())
        val writer = LensStateWriter()
        val staleToken = writer.begin()
        val newerToken = writer.begin()
        writer.update(newerToken) { it.copy(busy = true, isCapture = true) }
        val captureJob = AtomicReference<Job?>(null)
        val job = scope.launch(start = CoroutineStart.LAZY) { error("must not run") }
        captureJob.set(job)
        var clearedInFlight = false

        onCaptureJobCompletion(job, staleToken, captureJob, writer) {
            clearedInFlight = true
        }
        job.cancel()
        job.join()

        assertTrue("the stale job still releases its own in-flight flag", clearedInFlight)
        assertTrue("a newer request owns busy", writer.current().busy)
        assertTrue("a newer capture owns the banner", writer.current().isCapture)
        scope.cancel()
    }
}
