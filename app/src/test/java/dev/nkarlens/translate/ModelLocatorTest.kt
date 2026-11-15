package dev.nkarlens.translate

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

    private val requiredFiles = listOf(
        "model.bin",
        "config.json",
        "shared_vocabulary.json",
        "source.spm",
        "target.spm",
    )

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
    fun modelIsCompleteOnlyWithAllRequiredFiles() {
        val dir = temporaryFolder.newFolder("hy-ru")
        assertFalse(ModelLocator.isModelComplete(dir))

        requiredFiles.dropLast(1).forEach { File(dir, it).writeText("stub") }
        assertFalse(ModelLocator.isModelComplete(dir))

        File(dir, requiredFiles.last()).writeText("stub")
        assertTrue(ModelLocator.isModelComplete(dir))
    }

    @Test
    fun availableTargetsListsOnlyCompletePairs() {
        val root = temporaryFolder.newFolder("nmt")
        createCompleteModel(root, "hy-ru")
        assertEquals(setOf("ru"), ModelLocator.availableTargets(root))

        File(root, "hy-en").mkdirs()
        File(root, "hy-en/model.bin").writeText("stub")
        assertEquals(setOf("ru"), ModelLocator.availableTargets(root))

        createCompleteModel(root, "hy-en")
        assertEquals(setOf("ru", "en"), ModelLocator.availableTargets(root))
    }

    @Test
    fun cleanupRemovesStaleStagingAndRetainsCompleteTarget() {
        val root = temporaryFolder.newFolder("nmt-cleanup")
        val parent = root.parentFile
        createCompleteModel(root, "hy-ru")

        val staging = File(parent, "nmt-staging-stale").apply { mkdirs() }
        File(staging, "junk.txt").writeText("stale")

        val backup = File(root, "hy-ru.backup-1").apply { mkdirs() }
        File(backup, "model.bin").writeText("incomplete")

        ModelLocator.cleanupStaleArtifacts(root)

        assertFalse(staging.exists())
        assertTrue(ModelLocator.isModelComplete(File(root, "hy-ru")))
        assertFalse(File(root, "hy-ru.backup-1").exists())
    }

    private fun createCompleteModel(root: File, pair: String) {
        val dir = File(root, pair).apply { mkdirs() }
        requiredFiles.forEach { File(dir, it).writeText("stub") }
    }
}
