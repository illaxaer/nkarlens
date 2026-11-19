package dev.nkarlens.ui

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.jvm.Volatile

/**
 * Owns the three ViewModel jobs and the cleared flag so cancellation and join are testable
 * without Android. The ViewModel keeps the coroutine bodies; this class owns their lifecycle.
 * Cancellation rules match the previous inline code exactly:
 * - analyze cancels analysis + retranslate
 * - install cancels analysis + retranslate + install
 * - retranslate cancels retranslate
 * - setLensMode(false) cancels lens (launchLens replaces any previous lens job)
 *
 * Post-clear contract: `launch*` still launches and stores jobs after [clear]; the class does
 * not refuse post-clear launches. [joinAll] snapshots the three fields at call time and joins
 * whatever is present then. In production this is safe because `viewModelScope` is already
 * cancelled before `onCleared()` runs, so no new coordinator job can start.
 */
class JobCoordinator(private val scope: CoroutineScope) {

    private val lock = Any()
    private var analysis: Job? = null
    private var retranslate: Job? = null
    private var install: Job? = null
    private var lens: Job? = null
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
            scope.launch { block() }.also { analysis = it }
        }

    fun launchRetranslate(block: suspend CoroutineScope.() -> Unit): Job =
        synchronized(lock) {
            retranslate?.cancel()
            scope.launch { block() }.also { retranslate = it }
        }

    fun launchInstall(block: suspend CoroutineScope.() -> Unit): Job =
        synchronized(lock) {
            analysis?.cancel()
            retranslate?.cancel()
            install?.cancel()
            scope.launch { block() }.also { install = it }
        }

    fun launchLens(block: suspend CoroutineScope.() -> Unit): Job =
        synchronized(lock) {
            lens?.cancel()
            scope.launch { block() }.also { lens = it }
        }

    fun cancelLens() {
        synchronized(lock) { lens?.cancel() }
    }

    fun cancelAll() {
        synchronized(lock) {
            analysis?.cancel()
            retranslate?.cancel()
            install?.cancel()
            lens?.cancel()
        }
    }

    suspend fun joinAll() {
        val jobs = synchronized(lock) { listOfNotNull(analysis, retranslate, install, lens) }
        jobs.forEach { it.join() }
    }

    fun clear() {
        cleared = true
        cancelAll()
    }
}
