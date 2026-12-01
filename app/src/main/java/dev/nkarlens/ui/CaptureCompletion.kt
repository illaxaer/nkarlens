package dev.nkarlens.ui

import kotlinx.coroutines.Job
import java.util.concurrent.atomic.AtomicReference

/**
 * Completion cleanup shared by the capture path and its JVM test.
 *
 * The state of this capture's generation is cleared before the in-flight flag is released,
 * so a live frame accepted after the flag clears can never observe a stale capture banner.
 * [invokeOnCompletion] covers normal completion, failure, cancellation, and cancellation
 * before the job body starts.
 */
internal fun onCaptureJobCompletion(
    job: Job,
    token: Long,
    captureJob: AtomicReference<Job?>,
    writer: LensStateWriter,
    clearInFlight: () -> Unit,
) {
    job.invokeOnCompletion {
        writer.update(token) { it.captureFinished() }
        if (captureJob.compareAndSet(job, null)) {
            clearInFlight()
        }
    }
}
