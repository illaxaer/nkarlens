package dev.nkarlens.image

/**
 * A single-owner, multi-reader handle for a resource that must outlive its
 * readers (e.g. a [android.graphics.Bitmap] read by a background OCR job).
 *
 * The lease starts with one owner reference. [retire] drops it; the resource
 * is released only when the owner has retired and every [acquire]d reader has
 * called [release]. The release callback is invoked exactly once and outside
 * the internal lock.
 */
class RefCountedLease<T : Any>(
    val value: T,
    private val release: (T) -> Unit,
) {
    private val lock = Any()
    private var retired = false
    private var released = false
    private var readers = 0

    /** Adds a reader, or returns null once the lease has been retired/released. */
    fun acquire(): T? = synchronized(lock) {
        if (retired || released) {
            null
        } else {
            readers++
            value
        }
    }

    /** Drops one reader reference. Over-release is a programming error. */
    fun release() {
        val toRelease = synchronized(lock) {
            check(readers > 0) { "RefCountedLease release without acquire" }
            readers--
            takeIfReadyLocked()
        }
        if (toRelease != null) release(toRelease)
    }

    /** Drops the owner reference. Idempotent; release happens once at zero readers. */
    fun retire() {
        val toRelease = synchronized(lock) {
            if (!retired) {
                retired = true
                takeIfReadyLocked()
            } else {
                null
            }
        }
        if (toRelease != null) release(toRelease)
    }

    /** The value for geometry reads that do not need to keep it alive, or null if retired. */
    fun peek(): T? = synchronized(lock) {
        if (retired || released) null else value
    }

    private fun takeIfReadyLocked(): T? {
        if (retired && readers == 0 && !released) {
            released = true
            return value
        }
        return null
    }
}
