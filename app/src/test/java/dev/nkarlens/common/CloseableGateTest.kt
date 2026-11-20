package dev.nkarlens.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/**
 * `CloseableGate` serializes recognizer work against `close()`; the engine's private `lock`
 * serializes work against work. `PaddleOcrEngine` reuses this gate for the same
 * work-vs-close serialization the Tesseract engine had. These tests pin the gate contract,
 * which is the part testable on the JVM (ORT sessions are native).
 */
class CloseableGateTest {

    @Test
    fun closeDuringRecognizeDoesNotCrash() {
        val gate = CloseableGate("test")
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val finished = CountDownLatch(1)
        val error = AtomicReference<Throwable?>(null)
        val pool = Executors.newSingleThreadExecutor()
        pool.execute {
            try {
                gate.enter {
                    entered.countDown()
                    release.await(5, TimeUnit.SECONDS)
                }
            } catch (t: Throwable) {
                error.set(t)
            } finally {
                finished.countDown()
            }
        }
        assertTrue("worker never entered the gate", entered.await(5, TimeUnit.SECONDS))
        val closer = Thread { gate.close() }
        closer.start()
        // close() sets closed before it starts draining, so isClosed becoming true proves the
        // closer reached the wait; polling it removes the sleep-scheduling window.
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
        while (!gate.isClosed && System.nanoTime() < deadline) Thread.sleep(10)
        assertTrue("close() returned while a block was still in flight", closer.isAlive)
        release.countDown()
        closer.join(5_000)
        assertFalse("close() never returned", closer.isAlive)
        assertTrue("worker never finished", finished.await(5, TimeUnit.SECONDS))
        assertNull(error.get())
        assertTrue(gate.isClosed)
        pool.shutdownNow()
    }

    @Test
    fun enterAfterCloseFailsControlled() {
        val gate = CloseableGate("test")
        gate.close()
        assertThrows(IllegalStateException::class.java) { gate.enter { } }
        assertTrue(gate.isClosed)
    }

    @Test
    fun closeIsIdempotent() {
        val gate = CloseableGate("test")
        gate.close()
        gate.close()
        assertTrue(gate.isClosed)
    }

    @Test
    fun closeRunsBlockOnceAfterDrain() {
        val gate = CloseableGate("test")
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val runs = java.util.concurrent.atomic.AtomicInteger(0)
        val pool = Executors.newSingleThreadExecutor()
        pool.execute {
            gate.enter {
                entered.countDown()
                release.await(5, TimeUnit.SECONDS)
            }
        }
        assertTrue(entered.await(5, TimeUnit.SECONDS))
        val closer = Thread { gate.close { runs.incrementAndGet() } }
        closer.start()
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
        while (!gate.isClosed && System.nanoTime() < deadline) Thread.sleep(10)
        assertTrue("closer never reached close()", closer.isAlive)
        assertEquals("block ran before the in-flight work drained", 0, runs.get())
        release.countDown()
        closer.join(5_000)
        assertFalse("close() never returned", closer.isAlive)
        assertEquals(1, runs.get())
        gate.close { runs.incrementAndGet() }
        assertEquals("second close must not rerun the block", 1, runs.get())
        assertTrue(gate.isClosed)
        pool.shutdownNow()
    }
}
