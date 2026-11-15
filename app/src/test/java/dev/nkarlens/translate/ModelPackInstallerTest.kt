package dev.nkarlens.translate

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ModelPackInstallerTest {

    @get:Rule
    val temporaryFolder = TemporaryFolder()

    private lateinit var root: File

    @Before
    fun setUp() {
        root = File(temporaryFolder.newFolder("models"), "nmt")
    }

    @Test
    fun installsPairAtRoot() {
        val result = install(requiredFiles("hy-ru"))

        assertEquals(setOf("ru"), result.installedTargets)
        assertTrue(ModelLocator.isModelComplete(File(root, "hy-ru")))
    }

    @Test
    fun installsPairInsideWrapperDirectory() {
        val result = install(requiredFiles("pack/hy-en"))

        assertEquals(setOf("en"), result.installedTargets)
        assertTrue(ModelLocator.isModelComplete(File(root, "hy-en")))
    }

    @Test
    fun installsBothPairs() {
        val result = install(requiredFiles("hy-ru") + requiredFiles("hy-en"))

        assertEquals(setOf("ru", "en"), result.installedTargets)
        assertTrue(ModelLocator.isModelComplete(File(root, "hy-ru")))
        assertTrue(ModelLocator.isModelComplete(File(root, "hy-en")))
    }

    @Test
    fun invalidZipKeepsExistingPack() {
        install(requiredFiles("hy-ru", marker = "old") + file("hy-ru/old.txt", "old"))
        val oldModel = File(root, "hy-ru/model.bin").readBytes()

        assertThrows(ModelPackException::class.java) {
            install(listOf("hy-ru/model.bin" to "new".toByteArray()))
        }

        assertArrayEquals(oldModel, File(root, "hy-ru/model.bin").readBytes())
        assertTrue(ModelLocator.isModelComplete(File(root, "hy-ru")))
    }

    @Test
    fun rejectsPathTraversal() {
        val entries = listOf("../hy-ru/model.bin" to "evil".toByteArray())

        assertThrows(ModelPackException::class.java) { install(entries) }

        assertFalse(File(root.parentFile, "hy-ru").exists())
    }

    @Test
    fun rejectsAbsolutePath() {
        val entries = listOf("/hy-ru/model.bin" to "evil".toByteArray())

        assertThrows(ModelPackException::class.java) { install(entries) }

        assertFalse(File(root, "hy-ru").exists())
    }

    @Test
    fun replacesExistingPackInsteadOfMerging() {
        install(requiredFiles("hy-ru", marker = "old") + file("hy-ru/old.txt", "old"))

        install(requiredFiles("hy-ru", marker = "new") + file("hy-ru/new.txt", "new"))

        assertFalse(File(root, "hy-ru/old.txt").exists())
        assertTrue(File(root, "hy-ru/new.txt").exists())
        assertEquals("new", File(root, "hy-ru/model.bin").readText())
    }

    @Test
    fun skipsIncompletePairWhenAnotherPairIsComplete() {
        val entries = requiredFiles("hy-ru") + file("hy-en/model.bin", "incomplete")

        val result = install(entries)

        assertEquals(setOf("ru"), result.installedTargets)
        assertEquals(setOf("en"), result.skippedTargets)
        assertTrue(ModelLocator.isModelComplete(File(root, "hy-ru")))
        assertFalse(File(root, "hy-en").exists())
    }

    @Test
    fun emptyZipThrows() {
        assertThrows(ModelPackException::class.java) {
            ModelPackInstaller.install(ByteArrayInputStream(ByteArray(0)), root)
        }
    }

    @Test
    fun checksumMismatchThrows() {
        val entries = requiredFiles("hy-ru") + file(
            "manifest.sha256",
            "${"0".repeat(64)}  hy-ru/model.bin",
        )
        assertThrows(ModelPackException::class.java) { install(entries) }
    }

    @Test
    fun reportsProgress() {
        val progress = mutableListOf<Long>()

        val result = ModelPackInstaller.install(
            ByteArrayInputStream(zip(requiredFiles("hy-ru"))),
            root,
            onProgress = { progress += it },
        )

        assertTrue(result.bytesCopied > 0)
        assertEquals(result.bytesCopied, progress.last())
    }

    private fun install(entries: List<Pair<String, ByteArray>>): ModelPackInstallResult =
        ModelPackInstaller.install(ByteArrayInputStream(zip(entries)), root)

    private fun requiredFiles(prefix: String, marker: String = "model"): List<Pair<String, ByteArray>> =
        listOf(
            "model.bin",
            "config.json",
            "shared_vocabulary.json",
            "source.spm",
            "target.spm",
        ).map { file("$prefix/$it", marker) }

    private fun file(path: String, contents: String): Pair<String, ByteArray> =
        path to contents.toByteArray()

    private fun zip(entries: List<Pair<String, ByteArray>>): ByteArray {
        val output = ByteArrayOutputStream()
        ZipOutputStream(output).use { zip ->
            entries.forEach { (name, bytes) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(bytes)
                zip.closeEntry()
            }
        }
        return output.toByteArray()
    }
}
