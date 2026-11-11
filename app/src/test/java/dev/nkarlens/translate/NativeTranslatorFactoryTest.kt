package dev.nkarlens.translate

import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class NativeTranslatorFactoryTest {

    @get:Rule
    val temporaryFolder = TemporaryFolder()

    private val requiredFiles = listOf(
        "model.bin",
        "config.json",
        "shared_vocabulary.json",
        "source.spm",
        "target.spm",
    )

    @Test
    fun returnsNullWithoutCompleteModel() {
        val root = temporaryFolder.newFolder("nmt")
        assertNull(NativeTranslatorFactory.create(root))
    }

    @Test
    fun returnsNullWhenNativeLibraryIsUnavailableOnJvm() {
        val root = temporaryFolder.newFolder("nmt")
        val dir = File(root, "hy-ru").apply { mkdirs() }
        requiredFiles.forEach { File(dir, it).writeText("stub") }

        assertNull(NativeTranslatorFactory.create(root))
    }
}
