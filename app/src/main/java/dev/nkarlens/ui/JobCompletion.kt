package dev.nkarlens.ui

import kotlinx.coroutines.Job

/**
 * Releases [resource] when [this] job completes for any reason: normal
 * completion, failure, cancellation, or cancellation before the body started.
 */
internal fun <T : Any> Job.releaseOnCompletion(resource: T, release: (T) -> Unit) {
    invokeOnCompletion { release(resource) }
}
