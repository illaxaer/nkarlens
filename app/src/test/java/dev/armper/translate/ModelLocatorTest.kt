package dev.armper.translate

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class ModelLocatorTest {

    @get:Rule
    val temporaryFolder = TemporaryFolder()

    @Test
    fun modelDirUsesPairName() {
        val root = File("/tmp/models/nmt")
        assertEquals(File(root, "hy-ru"), ModelLocator.modelDir(root, "hy", "ru"))
    }

    @Test
    fun modelIsPresentOnlyWithModelBin() {
        val dir = temporaryFolder.newFolder("hy-ru")
        assertFalse(ModelLocator.isModelPresent(dir))
        File(dir, "model.bin").writeText("stub")
        assertTrue(ModelLocator.isModelPresent(dir))
    }

    @Test
    fun availableTargetsListsPresentPairs() {
        val root = temporaryFolder.newFolder("nmt")
        File(root, "hy-ru").mkdirs()
        File(root, "hy-ru/model.bin").writeText("stub")
        assertEquals(setOf("ru"), ModelLocator.availableTargets(root))

        File(root, "hy-en").mkdirs()
        File(root, "hy-en/model.bin").writeText("stub")
        assertEquals(setOf("ru", "en"), ModelLocator.availableTargets(root))
    }
}
