package dev.nkarlens.translate

import java.io.File
import java.io.InputStream
import java.security.MessageDigest
import java.util.UUID
import java.util.zip.ZipInputStream

/** Thrown when a selected ZIP is not a usable Nkarlens model pack. */
class ModelPackException(message: String) : Exception(message)

data class ModelPackInstallResult(
    val installedTargets: Set<String>,
    val skippedTargets: Set<String>,
    val bytesCopied: Long,
)

/**
 * Installs Nkarlens translation model packs (NLLB-200 or Marian) from a ZIP selected
 * through the Storage Access Framework.
 *
 * The archive may contain `hy-ru/` and/or `hy-en/` at the root or inside a wrapper
 * directory. Each pair must contain the files required by [ModelLocator.isModelComplete].
 * Only files below a recognised pair directory are extracted.
 */
object ModelPackInstaller {

    private const val MAX_ENTRIES = 10_000
    // 800 MB total / 700 MB per entry: fits the largest evaluated research
    // pack (NLLB-200-600M int8, model.bin 594 MB, pair ~609 MB) with headroom.
    private const val MAX_TOTAL_BYTES = 800L * 1024L * 1024L
    private const val MAX_ENTRY_BYTES = 700L * 1024L * 1024L
    private const val BUFFER_SIZE = 64 * 1024
    private const val PROGRESS_STEP = 1024L * 1024L

    fun install(
        input: InputStream,
        root: File,
        onProgress: (Long) -> Unit = {},
    ): ModelPackInstallResult {
        val pairNames = ModelLocator.TARGET_LANGUAGES
            .map { "${ModelLocator.SOURCE_LANGUAGE}-$it" }
            .toSet()
        ModelLocator.cleanupStaleArtifacts(root)
        val parent = root.parentFile
            ?: throw ModelPackException("Model root has no parent directory")
        if (!parent.isDirectory && !parent.mkdirs()) {
            throw ModelPackException("Could not create model directory: ${parent.absolutePath}")
        }

        val staging = File(parent, "nmt-staging-${UUID.randomUUID()}")
        if (!staging.mkdirs()) {
            throw ModelPackException("Could not create staging directory: ${staging.absolutePath}")
        }

        var bytesCopied = 0L
        var entries = 0
        val digests = mutableMapOf<String, String>()
        try {
            ZipInputStream(input.buffered()).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    entries += 1
                    if (entries > MAX_ENTRIES) {
                        throw ModelPackException("Archive contains too many entries")
                    }

                    val path = entry.name.replace('\\', '/')
                    if (path.startsWith("/")) {
                        throw ModelPackException("Archive contains an absolute path")
                    }
                    val parts = path.split('/').filter { it.isNotEmpty() }
                    if (parts.any { it == "." || it == ".." }) {
                        throw ModelPackException("Archive contains an unsafe path")
                    }

                    val isManifest = !entry.isDirectory && parts.isNotEmpty() && parts.last() == "manifest.sha256"

                    val pairIndex = parts.indexOfFirst { it in pairNames }
                    if (!entry.isDirectory && (pairIndex >= 0 || isManifest)) {
                        val output = if (isManifest) {
                            File(staging, "manifest.sha256")
                        } else {
                            val pair = parts[pairIndex]
                            val relative = parts.drop(pairIndex + 1)
                            if (relative.isEmpty()) {
                                zip.closeEntry()
                                continue
                            }
                            val pairRoot = File(staging, pair)
                            val candidate = File(pairRoot, relative.joinToString("/"))
                            val canonicalPair = pairRoot.canonicalFile
                            val canonicalOutput = candidate.canonicalFile
                            if (!canonicalOutput.path.startsWith(canonicalPair.path + File.separator)) {
                                throw ModelPackException("Archive entry escapes the model directory")
                            }
                            canonicalOutput
                        }
                        val canonicalStaging = staging.canonicalFile
                        val canonicalOutput = output.canonicalFile
                        if (isManifest) {
                            if (!canonicalOutput.path.startsWith(canonicalStaging.path + File.separator) &&
                                canonicalOutput != canonicalStaging) {
                                throw ModelPackException("Archive entry escapes the model directory")
                            }
                        }
                        canonicalOutput.parentFile?.mkdirs()

                        val digest = MessageDigest.getInstance("SHA-256")
                        var entryBytes = 0L
                        var lastReported = bytesCopied
                        canonicalOutput.outputStream().buffered().use { out ->
                            val buffer = ByteArray(BUFFER_SIZE)
                            while (true) {
                                val read = zip.read(buffer)
                                if (read <= 0) break
                                out.write(buffer, 0, read)
                                digest.update(buffer, 0, read)
                                bytesCopied += read
                                entryBytes += read
                                if (entryBytes > MAX_ENTRY_BYTES) {
                                    throw ModelPackException("Archive entry is too large")
                                }
                                if (bytesCopied > MAX_TOTAL_BYTES) {
                                    throw ModelPackException("Archive is too large")
                                }
                                if (bytesCopied - lastReported >= PROGRESS_STEP) {
                                    lastReported = bytesCopied
                                    onProgress(bytesCopied)
                                }
                            }
                        }
                        val key = canonicalOutput.relativeTo(canonicalStaging).path.replace('\\', '/')
                        digests[key] = digest.digest().joinToString("") { "%02x".format(it) }
                    }
                    zip.closeEntry()
                }
            }

            val manifestFile = File(staging, "manifest.sha256")
            if (manifestFile.isFile) {
                manifestFile.readLines().forEach { rawLine ->
                    val line = rawLine.trim()
                    if (line.isEmpty()) return@forEach
                    val fields = line.split(Regex("\\s+"))
                    if (fields.size < 2) {
                        throw ModelPackException("Invalid manifest entry: $line")
                    }
                    val expected = fields[0]
                    val manifestPath = fields[1].removePrefix("./")
                    val computed = digests[manifestPath]
                        ?: throw ModelPackException("Manifest lists missing file: $manifestPath")
                    if (!computed.equals(expected, ignoreCase = true)) {
                        throw ModelPackException("Checksum mismatch for $manifestPath")
                    }
                }
            }

            val completePairs = pairNames.filter { pair ->
                ModelLocator.isModelComplete(File(staging, pair))
            }
            if (completePairs.isEmpty()) {
                throw ModelPackException(
                    "Archive does not contain a complete hy-ru or hy-en model pack",
                )
            }

            val skipped = pairNames.filter { pair ->
                pair !in completePairs && File(staging, pair).exists()
            }.map { it.substringAfter('-') }.toSet()

            val installed = completePairs.map { pair ->
                val targetCode = pair.substringAfter('-')
                val target = ModelLocator.modelDir(root, ModelLocator.SOURCE_LANGUAGE, targetCode)
                replaceDirectory(File(staging, pair), target)
                targetCode
            }.toSet()

            onProgress(bytesCopied)
            return ModelPackInstallResult(
                installedTargets = installed,
                skippedTargets = skipped,
                bytesCopied = bytesCopied,
            )
        } finally {
            staging.deleteRecursively()
        }
    }

    private fun replaceDirectory(source: File, target: File) {
        val parent = target.parentFile
            ?: throw ModelPackException("Model target has no parent directory")
        if (!parent.isDirectory && !parent.mkdirs()) {
            throw ModelPackException("Could not create model directory: ${parent.absolutePath}")
        }

        val backup = File(parent, "${target.name}.backup-${UUID.randomUUID()}")
        val hadTarget = target.exists()
        if (hadTarget && !target.renameTo(backup)) {
            throw ModelPackException("Could not back up the existing model pack")
        }

        try {
            if (!source.renameTo(target)) {
                if (!source.copyRecursively(target, overwrite = true)) {
                    throw ModelPackException("Could not copy the model pack into place")
                }
                source.deleteRecursively()
            }
            if (hadTarget) backup.deleteRecursively()
        } catch (e: Exception) {
            target.deleteRecursively()
            if (hadTarget && backup.exists()) {
                backup.renameTo(target)
            }
            throw e
        }
    }
}
