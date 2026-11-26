package dev.nkarlens.translate

import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * Covers the dynamic [NativeTranslator.name] resolution that depends on the presence of
 * `nllb_tags.txt` in the loaded model directory. NLLB packs ship that file; Marian OPUS-MT
 * packs do not.
 */
class NativeTranslatorNameTest {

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
        var nextHandle = 1L
        override fun create(modelDir: String, nThreads: Int, appendSourceEos: Boolean): Long =
            nextHandle++
        override fun translate(handle: Long, text: String, beamSize: Int): String = "T:$text"
        override fun translateBatch(handle: Long, lines: Array<String>, beamSize: Int): Array<String> =
            lines.map { "B:$it" }.toTypedArray()
        override fun close(handle: Long) = Unit
    }

    private fun createCompleteModel(root: File, pair: String, withNllbTags: Boolean = false) {
        val dir = File(root, pair).apply { mkdirs() }
        requiredFiles.forEach { File(dir, it).writeText("stub") }
        if (withNllbTags) {
            File(dir, "nllb_tags.txt").writeText("hye_Armn\nrus_Cyrl\n")
        }
    }

    @Test
    fun defaultNameIsOpusMt() {
        val root = temporaryFolder.newFolder("nmt")
        createCompleteModel(root, "hy-ru")
        val translator = NativeTranslator(FakeBridge(), root)

        assertEquals("OPUS-MT / CTranslate2 JNI", translator.name)
    }

    @Test
    fun nameSwitchesToNllbWhenNllbTagsPresent() {
        val root = temporaryFolder.newFolder("nmt")
        createCompleteModel(root, "hy-ru", withNllbTags = true)
        val translator = NativeTranslator(FakeBridge(), root)

        translator.preload("hy", "ru")

        assertEquals("NLLB-200 / CTranslate2 JNI", translator.name)
    }

    @Test
    fun nameStaysOpusMtWhenNoNllbTags() {
        val root = temporaryFolder.newFolder("nmt")
        createCompleteModel(root, "hy-en")
        val translator = NativeTranslator(FakeBridge(), root)

        translator.preload("hy", "en")

        assertEquals("OPUS-MT / CTranslate2 JNI", translator.name)
    }

    @Test
    fun nameReflectsNllbWhenAnyPackIsNllb() {
        val root = temporaryFolder.newFolder("nmt")
        createCompleteModel(root, "hy-en")
        createCompleteModel(root, "hy-ru", withNllbTags = true)
        val translator = NativeTranslator(FakeBridge(), root)

        // Load the Marian OPUS-MT pack first; name must still be OPUS-MT.
        translator.preload("hy", "en")
        assertEquals("OPUS-MT / CTranslate2 JNI", translator.name)

        // Loading the NLLB pack afterwards flips the name.
        translator.preload("hy", "ru")
        assertEquals("NLLB-200 / CTranslate2 JNI", translator.name)
    }
}
