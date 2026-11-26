package dev.nkarlens.translate

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class NativeTranslatorTest {

    @get:Rule
    val temporaryFolder = TemporaryFolder()

    private val requiredFiles = listOf(
        "model.bin",
        "config.json",
        "shared_vocabulary.json",
        "source.spm",
        "target.spm",
    )

    private class FakeBridge : NativeBridge {
        val created = mutableListOf<Triple<String, Int, Boolean>>()
        val closed = mutableListOf<Long>()
        val translatedTexts = mutableListOf<String>()
        val successfulTexts = mutableListOf<String>()
        var translateCalls = 0
        var batchCalls = 0
        var nextHandle = 1L
        var createResult: Long? = null
        var batchSizeMismatch = false
        var failAbove: Int? = null

        override fun create(modelDir: String, nThreads: Int, appendSourceEos: Boolean): Long {
            created += Triple(modelDir, nThreads, appendSourceEos)
            return createResult ?: nextHandle++
        }

        override fun translate(handle: Long, text: String, beamSize: Int): String {
            translateCalls++
            translatedTexts += text
            if (failAbove != null && text.length > failAbove!!) {
                throw IllegalStateException(
                    "No position encodings are defined for positions >= 512",
                )
            }
            successfulTexts += text
            return "T:$text"
        }

        override fun translateBatch(handle: Long, lines: Array<String>, beamSize: Int): Array<String> {
            batchCalls++
            return if (batchSizeMismatch) {
                emptyArray()
            } else {
                lines.map { "B:$it" }.toTypedArray()
            }
        }

        override fun close(handle: Long) {
            closed += handle
        }
    }

    @Test
    fun preloadCreatesAndCachesHandle() {
        val root = temporaryFolder.newFolder("nmt")
        createCompleteModel(root, "hy-ru")
        val bridge = FakeBridge()
        val translator = NativeTranslator(bridge, root)

        assertTrue(translator.preload("hy", "ru"))
        assertTrue(translator.preload("hy", "ru"))
        assertEquals(1, bridge.created.size)
        assertEquals(4, bridge.created.single().second)
        assertTrue(bridge.created.single().third)
    }

    @Test
    fun preloadCreatesHandlePerPair() {
        val root = temporaryFolder.newFolder("nmt")
        createCompleteModel(root, "hy-ru")
        createCompleteModel(root, "hy-en")
        val bridge = FakeBridge()
        val translator = NativeTranslator(bridge, root)

        assertTrue(translator.preload("hy", "ru"))
        assertTrue(translator.preload("hy", "en"))
        assertEquals(2, bridge.created.size)
        assertTrue(bridge.created.any { it.first.endsWith("hy-ru") })
        assertTrue(bridge.created.any { it.first.endsWith("hy-en") })
    }

    @Test
    fun translateUsesNativeBridge() {
        val root = temporaryFolder.newFolder("nmt")
        createCompleteModel(root, "hy-ru")
        val translator = NativeTranslator(FakeBridge(), root)

        assertEquals("T:Բարեւ", translator.translate("Բարեւ", "hy", "ru"))
    }

    @Test
    fun longTextIsTranslatedInChunks() {
        val root = temporaryFolder.newFolder("nmt")
        createCompleteModel(root, "hy-ru")
        val bridge = FakeBridge()
        val translator = NativeTranslator(bridge, root)
        val text = (1..50).joinToString(" ") { "Բարեւ, ինչպես եք։" }

        val result = translator.translate(text, "hy", "ru")

        assertTrue(bridge.translateCalls > 1)
        assertTrue(bridge.translatedTexts.all { it.length <= TextChunker.MAX_CHARS })
        assertEquals(
            bridge.translatedTexts.joinToString(" ") { "T:$it" },
            result,
        )
    }

    @Test
    fun lengthErrorRetriesWithSmallerChunks() {
        val root = temporaryFolder.newFolder("nmt")
        createCompleteModel(root, "hy-ru")
        val bridge = FakeBridge().apply { failAbove = 300 }
        val translator = NativeTranslator(bridge, root)
        val text = (1..30).joinToString(" ") { "Բարեւ, ինչպես եք։" }

        val result = translator.translate(text, "hy", "ru")

        assertTrue(result.isNotEmpty())
        assertTrue(bridge.successfulTexts.isNotEmpty())
        assertTrue(bridge.successfulTexts.all { it.length <= 300 })
    }

    @Test
    fun translateBatchUsesNativeBatch() {
        val root = temporaryFolder.newFolder("nmt")
        createCompleteModel(root, "hy-ru")
        val bridge = FakeBridge()
        val translator = NativeTranslator(bridge, root)

        assertEquals(
            listOf("B:one", "B:two"),
            translator.translateLines(listOf("one", "two"), "hy", "ru"),
        )
        assertEquals(1, bridge.batchCalls)
        assertEquals(0, bridge.translateCalls)
    }

    @Test
    fun batchSizeMismatchFallsBackToPerLine() {
        val root = temporaryFolder.newFolder("nmt")
        createCompleteModel(root, "hy-ru")
        val bridge = FakeBridge().apply { batchSizeMismatch = true }
        val translator = NativeTranslator(bridge, root)

        assertEquals(
            listOf("T:one", "T:two"),
            translator.translateLines(listOf("one", "two"), "hy", "ru"),
        )
        assertEquals(1, bridge.batchCalls)
        assertEquals(2, bridge.translateCalls)
    }

    @Test
    fun emptyBatchDoesNotCreateHandle() {
        val bridge = FakeBridge()
        val translator = NativeTranslator(bridge, temporaryFolder.newFolder("nmt"))

        assertTrue(translator.translateLines(emptyList(), "hy", "ru").isEmpty())
        assertTrue(bridge.created.isEmpty())
    }

    @Test
    fun closeClosesAllHandles() {
        val root = temporaryFolder.newFolder("nmt")
        createCompleteModel(root, "hy-ru")
        createCompleteModel(root, "hy-en")
        val bridge = FakeBridge()
        val translator = NativeTranslator(bridge, root)

        translator.preload("hy", "ru")
        translator.preload("hy", "en")
        translator.close()

        assertEquals(setOf(1L, 2L), bridge.closed.toSet())
    }

    @Test
    fun incompleteModelThrows() {
        val root = temporaryFolder.newFolder("nmt")
        File(root, "hy-ru").mkdirs()
        val translator = NativeTranslator(FakeBridge(), root)

        val error = assertThrows(IllegalStateException::class.java) {
            translator.translate("text", "hy", "ru")
        }
        assertTrue(error.message.orEmpty().contains("incomplete"))
    }

    @Test
    fun createFailureMakesPreloadReturnFalse() {
        val root = temporaryFolder.newFolder("nmt")
        createCompleteModel(root, "hy-ru")
        val bridge = FakeBridge().apply { createResult = 0L }
        val translator = NativeTranslator(bridge, root)

        assertFalse(translator.preload("hy", "ru"))
    }

    @Test
    fun createFailureMakesTranslateThrow() {
        val root = temporaryFolder.newFolder("nmt")
        createCompleteModel(root, "hy-ru")
        val bridge = FakeBridge().apply { createResult = 0L }
        val translator = NativeTranslator(bridge, root)

        assertThrows(IllegalStateException::class.java) {
            translator.translate("text", "hy", "ru")
        }
    }

    @Test
    fun unhealthyTranslatorIsNotReportedAvailable() {
        val root = temporaryFolder.newFolder("nmt")
        createCompleteModel(root, "hy-ru")
        val bridge = FakeBridge().apply { createResult = 0L }
        val translator = NativeTranslator(bridge, root)

        assertFalse(translator.preload("hy", "ru"))
        assertFalse(translator.isHealthy("ru"))
    }

    @Test
    fun translationFailureMarksTranslatorUnhealthy() {
        val root = temporaryFolder.newFolder("nmt")
        createCompleteModel(root, "hy-ru")
        val bridge = FakeBridge().apply { failAbove = 1 }
        val translator = NativeTranslator(bridge, root)
        val longText = (1..30).joinToString(" ") { "Բարեւ, ինչպես եք։" }

        assertThrows(IllegalStateException::class.java) {
            translator.translate(longText, "hy", "ru")
        }
        assertFalse(translator.isHealthy("ru"))
    }

    private fun createCompleteModel(root: File, pair: String) {
        val dir = File(root, pair).apply { mkdirs() }
        requiredFiles.forEach { File(dir, it).writeText("stub") }
    }
}
