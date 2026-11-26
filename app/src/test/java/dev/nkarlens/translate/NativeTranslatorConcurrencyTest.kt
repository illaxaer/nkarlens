package dev.nkarlens.translate

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class NativeTranslatorConcurrencyTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    private class FakeBridge : NativeBridge {
        val created = mutableListOf<String>()
        val closed = mutableListOf<Long>()
        val started = CountDownLatch(1)
        var translateDelayMs = 0L
        var nextHandle = 1L

        override fun create(modelDir: String, nThreads: Int, appendSourceEos: Boolean): Long = nextHandle++
        override fun translate(handle: Long, text: String, beamSize: Int): String {
            started.countDown()
            if (translateDelayMs > 0) Thread.sleep(translateDelayMs)
            return "T:$text"
        }
        override fun translateBatch(handle: Long, lines: Array<String>, beamSize: Int): Array<String> =
            lines.map { "B:$it" }.toTypedArray()
        override fun close(handle: Long) { closed += handle }
    }

    private fun createCompleteModel(root: File, pair: String) {
        val dir = File(root, pair).apply { mkdirs() }
        listOf("model.bin", "config.json", "shared_vocabulary.json", "source.spm", "target.spm")
            .forEach { File(dir, it).writeText("stub") }
    }

    @Test
    fun closeDuringTranslateDoesNotCrash() {
        val root = temporaryFolder.newFolder("nmt")
        createCompleteModel(root, "hy-ru")
        val bridge = FakeBridge().apply { translateDelayMs = 200 }
        val translator = NativeTranslator(bridge, root)
        val executor = Executors.newSingleThreadExecutor()
        val future = executor.submit(java.util.concurrent.Callable { translator.translate("text", "hy", "ru") })

        assertTrue(bridge.started.await(1, TimeUnit.SECONDS))
        translator.close()

        assertEquals("T:text", future.get(5, TimeUnit.SECONDS))
        assertEquals(setOf(1L), bridge.closed.toSet())
        executor.shutdownNow()
    }

    @Test
    fun translateAfterCloseFailsControlled() {
        val root = temporaryFolder.newFolder("nmt")
        createCompleteModel(root, "hy-ru")
        val translator = NativeTranslator(FakeBridge(), root)
        translator.close()

        val error = assertThrows(IllegalStateException::class.java) {
            translator.translate("text", "hy", "ru")
        }
        assertTrue(error.message.orEmpty().contains("closed"))
    }

    @Test
    fun preloadAfterCloseReturnsFalse() {
        val root = temporaryFolder.newFolder("nmt")
        createCompleteModel(root, "hy-ru")
        val translator = NativeTranslator(FakeBridge(), root)
        translator.close()

        assertFalse(translator.preload("hy", "ru"))
    }

    @Test
    fun closeIsIdempotent() {
        val root = temporaryFolder.newFolder("nmt")
        createCompleteModel(root, "hy-ru")
        val bridge = FakeBridge()
        val translator = NativeTranslator(bridge, root)
        translator.preload("hy", "ru")

        translator.close()
        translator.close()

        assertEquals(listOf(1L), bridge.closed)
    }
}
