package dev.nkarlens.common

/**
 * Serializes work against close without Android dependencies.
 *
 * [enter] fails fast once the gate is closed; [close] marks the gate closed, waits for every
 * in-flight [enter] block to finish, then runs its block exactly once. Replaces ad-hoc
 * `@Synchronized` + flag pairs.
 */
class CloseableGate(private val name: String) {

    // Kotlin hides Object.wait/notifyAll on Any, so those two calls cast to the JVM type.
    private val monitor = Any()
    private var closed = false
    private var inFlight = 0

    val isClosed: Boolean
        get() = synchronized(monitor) { closed }

    fun <T> enter(block: () -> T): T {
        synchronized(monitor) {
            check(!closed) { "$name is closed" }
            inFlight += 1
        }
        try {
            return block()
        } finally {
            synchronized(monitor) {
                inFlight -= 1
                if (inFlight == 0) (monitor as java.lang.Object).notifyAll()
            }
        }
    }

    fun close(block: () -> Unit = {}) {
        synchronized(monitor) {
            if (closed) return
            closed = true
            while (inFlight > 0) {
                try {
                    (monitor as java.lang.Object).wait()
                } catch (ignored: InterruptedException) {
                    Thread.currentThread().interrupt()
                }
            }
            block()
        }
    }
}
