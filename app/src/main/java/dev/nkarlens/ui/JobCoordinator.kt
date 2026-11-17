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
 */
class JobCoordinator(private val scope: CoroutineScope) {

    private val lock = Any()
    private var analysis: Job? = null
    private var retranslate: Job? = null
    private var install: Job? = null
    @Volatile private var cleared = false

    val isCleared: Boolean get() = cleared

    val isAnalyzing: Boolean
        get() = synchronized(lock) { analysis?.isActive == true }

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

    fun cancelAll() {
        synchronized(lock) {
            analysis?.cancel()
            retranslate?.cancel()
            install?.cancel()
        }
    }

    suspend fun joinAll() {
        val jobs = synchronized(lock) { listOfNotNull(analysis, retranslate, install) }
        jobs.forEach { it.join() }
    }

    fun clear() {
        cleared = true
        cancelAll()
    }
}
