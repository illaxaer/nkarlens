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
}
