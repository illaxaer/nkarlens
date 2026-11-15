package dev.nkarlens.translate

import android.content.Context
import java.io.File

/**
 * Locates side-loaded model packs.
 *
 * v1 expects `<external files dir>/models/nmt/hy-ru/` and `.../hy-en/`, each containing
 * `model.bin`, `config.json`, `shared_vocabulary.json`, `source.spm` and `target.spm`.
 * The packs are not committed and are not downloaded by the app.
 */
object ModelLocator {

    const val SOURCE_LANGUAGE = "hy"
    val TARGET_LANGUAGES = listOf("ru", "en")

    private val REQUIRED_FILES = listOf(
        "model.bin",
        "config.json",
        "shared_vocabulary.json",
        "source.spm",
        "target.spm",
    )

    fun nmtRoot(context: Context): File =
        File(context.getExternalFilesDir(null) ?: context.filesDir, "models/nmt")

    fun modelDir(root: File, source: String, target: String): File = File(root, "$source-$target")

    /** Legacy check used by the temporary AAR path; native packs need [isModelComplete]. */
    fun isModelPresent(dir: File): Boolean = File(dir, "model.bin").isFile

    fun isModelComplete(dir: File): Boolean = REQUIRED_FILES.all { File(dir, it).isFile }

    fun availableTargets(root: File, source: String = SOURCE_LANGUAGE): Set<String> =
        TARGET_LANGUAGES.filter { isModelComplete(modelDir(root, source, it)) }.toSet()

    /**
     * Removes leftovers from interrupted model pack installs.
     *
     * Staging directories (`nmt-staging-*`) in [root]'s parent are always deleted.
     * For every known target pair:
     *  - if the target is complete, any `*.backup*` directories are deleted;
     *  - if the target is missing or incomplete and a backup exists, the newest
     *    backup is restored in its place and the other backups are removed.
     */
    fun cleanupStaleArtifacts(root: File) {
        val parent = root.parentFile
        if (parent != null && parent.isDirectory) {
            parent.listFiles()?.forEach { entry ->
                if (entry.isDirectory && entry.name.startsWith("nmt-staging-")) {
                    entry.deleteRecursively()
                }
            }
        }

        for (targetLanguage in TARGET_LANGUAGES) {
            val target = modelDir(root, SOURCE_LANGUAGE, targetLanguage)
            val backupPrefix = "${target.name}.backup"
            val backups = if (root.isDirectory) {
                root.listFiles()
                    ?.filter { it.name.startsWith(backupPrefix) }
                    ?.sortedWith(
                        compareByDescending<File> { it.lastModified() }
                            .thenByDescending { it.name },
                    )
                    ?: emptyList()
            } else {
                emptyList()
            }

            if (target.exists() && isModelComplete(target)) {
                backups.forEach { it.deleteRecursively() }
            } else if (backups.isNotEmpty()) {
                if (target.exists()) {
                    target.deleteRecursively()
                }
                val newest = backups.first()
                if (!newest.renameTo(target)) {
                    newest.copyRecursively(target, overwrite = true)
                    newest.deleteRecursively()
                }
                backups.drop(1).forEach { it.deleteRecursively() }
            }
        }
    }
}
