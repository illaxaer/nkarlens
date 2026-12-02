package dev.nkarlens.ui

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.jvm.Volatile

/**
 * Owns the ViewModel jobs and the cleared flag so cancellation and join are testable
 * without Android. The ViewModel keeps the coroutine bodies; this class owns their lifecycle.
 * Cancellation rules:
 * - launchAnalysis cancels analysis + retranslate + accurate + edit
 * - launchInstall cancels analysis + retranslate + accurate + install + edit
 * - launchRetranslate cancels retranslate + accurate (a new full pass supersedes manual refinement)
 * - launchAccurate cancels the previous accurate job (one manual refinement at a time)
 * - cancelRetranslate cancels retranslate + accurate («Править рамки» mid-pass)
 * - launchLens replaces any previous lens job; launchEdit replaces the previous edit job
 *   (edit re-recognize runs one at a time); launchTap adds a tap translation job and joins
 *   all outstanding taps on clear (two different blocks may translate concurrently)
 *
 * Post-clear contract: `launch*` still launches and stores jobs after [clear]; the class does
 * not refuse post-clear launches. [joinAll] snapshots the job fields at call time and joins
 * whatever is present then. In production this is safe because `viewModelScope` is already
 * cancelled before `onCleared()` runs, so no new coordinator job can start.
 */
class JobCoordinator(private val scope: CoroutineScope) {

    private val lock = Any()
    private var analysis: Job? = null
    private var retranslate: Job? = null
    private var accurate: Job? = null
    private var install: Job? = null
    private var lens: Job? = null
    private var edit: Job? = null
    private val taps = mutableSetOf<Job>()
    @Volatile private var cleared = false

    val isCleared: Boolean get() = cleared

    val isAnalyzing: Boolean
        get() = synchronized(lock) { analysis?.isActive == true }

    val isLensActive: Boolean
        get() = synchronized(lock) { lens?.isActive == true }

    fun launchAnalysis(block: suspend CoroutineScope.() -> Unit): Job =
        synchronized(lock) {
            analysis?.cancel()
            retranslate?.cancel()
            accurate?.cancel()
            edit?.cancel()
            scope.launch { block() }.also { analysis = it }
        }

    fun launchRetranslate(block: suspend CoroutineScope.() -> Unit): Job =
        synchronized(lock) {
            retranslate?.cancel()
            accurate?.cancel()
            scope.launch { block() }.also { retranslate = it }
        }

    fun launchAccurate(block: suspend CoroutineScope.() -> Unit): Job =
        synchronized(lock) {
            accurate?.cancel()
            scope.launch { block() }.also { accurate = it }
        }

    fun launchInstall(block: suspend CoroutineScope.() -> Unit): Job =
        synchronized(lock) {
            analysis?.cancel()
            retranslate?.cancel()
            accurate?.cancel()
            install?.cancel()
            edit?.cancel()
            scope.launch { block() }.also { install = it }
        }

    fun launchLens(
        start: CoroutineStart = CoroutineStart.DEFAULT,
        block: suspend CoroutineScope.() -> Unit,
    ): Job =
        synchronized(lock) {
            lens?.cancel()
            scope.launch(start = start) { block() }.also { lens = it }
        }

    fun launchEdit(block: suspend CoroutineScope.() -> Unit): Job =
        synchronized(lock) {
            edit?.cancel()
            scope.launch { block() }.also { edit = it }
        }

    fun launchTap(block: suspend CoroutineScope.() -> Unit): Job =
        synchronized(lock) {
            val job = scope.launch { block() }
            taps += job
            job.invokeOnCompletion {
                synchronized(lock) { taps -= job }
            }
            job
        }

    fun cancelLens() {
        synchronized(lock) { lens?.cancel() }
    }

    fun cancelEdit() {
        synchronized(lock) { edit?.cancel() }
    }

    fun cancelTap() {
        synchronized(lock) { taps.toList().forEach { it.cancel() } }
    }

    fun cancelRetranslate() {
        synchronized(lock) {
            retranslate?.cancel()
            accurate?.cancel()
        }
    }

    fun cancelAccurate() {
        synchronized(lock) { accurate?.cancel() }
    }

    fun cancelAll() {
        synchronized(lock) {
            analysis?.cancel()
            retranslate?.cancel()
            accurate?.cancel()
            install?.cancel()
            lens?.cancel()
            edit?.cancel()
            taps.toList().forEach { it.cancel() }
        }
    }

    suspend fun joinAll() {
        val jobs = synchronized(lock) {
            listOfNotNull(analysis, retranslate, accurate, install, lens, edit) + taps.toList()
        }
        jobs.forEach { it.join() }
    }

    fun clear() {
        cleared = true
        cancelAll()
    }
}
