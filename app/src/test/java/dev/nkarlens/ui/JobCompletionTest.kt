package dev.nkarlens.ui

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicBoolean

class JobCompletionTest {
    @Test
    fun releaseRunsWhenCancelledBeforeStart() = runBlocking {
        val scope = CoroutineScope(Dispatchers.Default + Job())
        val released = AtomicBoolean(false)
        val job = scope.launch(start = CoroutineStart.LAZY) { error("must not run") }
        job.releaseOnCompletion(Unit) { released.set(true) }
        job.cancel()
        job.join()
        assertTrue(released.get())
    }

    @Test
    fun releaseRunsOnNormalCompletion() = runBlocking {
        val scope = CoroutineScope(Dispatchers.Default + Job())
        val released = AtomicBoolean(false)
        val job = scope.launch { }
        job.releaseOnCompletion(Unit) { released.set(true) }
        job.join()
        assertTrue(released.get())
    }
}
