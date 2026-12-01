package dev.nkarlens.image

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class RefCountedLeaseTest {
    private class FakeResource { var released = false }

    @Test
    fun acquireAfterRetireReturnsNull() {
        val lease = RefCountedLease(FakeResource()) { it.released = true }
        lease.retire()
        assertNull(lease.acquire())
    }

    @Test
    fun retireWaitsForOutstandingLease() {
        val resource = FakeResource()
        val lease = RefCountedLease(resource) { it.released = true }
        val acquired = lease.acquire()
        assertSame(resource, acquired)
        lease.retire()
        assertFalse(resource.released)
        lease.release()
        assertTrue(resource.released)
    }

    @Test
    fun retireIsIdempotentAndReleasesOnce() {
        val resource = FakeResource()
        val lease = RefCountedLease(resource) { it.released = true }
        lease.retire()
        lease.retire()
        assertTrue(resource.released)
    }

    @Test(expected = IllegalStateException::class)
    fun doubleReleaseFails() {
        val lease = RefCountedLease(FakeResource()) { it.released = true }
        val acquired = lease.acquire()!!
        lease.release()
        lease.release()
    }
}
