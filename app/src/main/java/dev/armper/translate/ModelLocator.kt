package dev.armper.translate

import android.content.Context
import java.io.File

/**
 * Locates side-loaded model packs.
 *
 * v1 expects `<external files dir>/models/nmt/hy-ru/model.bin` and `.../hy-en/model.bin`.
 * The packs are not committed and are not downloaded by the app.
 */
object ModelLocator {

    const val SOURCE_LANGUAGE = "hy"
    val TARGET_LANGUAGES = listOf("ru", "en")

    fun nmtRoot(context: Context): File =
        File(context.getExternalFilesDir(null) ?: context.filesDir, "models/nmt")

    fun modelDir(root: File, source: String, target: String): File = File(root, "$source-$target")

    fun isModelPresent(dir: File): Boolean = File(dir, "model.bin").isFile

    fun availableTargets(root: File, source: String = SOURCE_LANGUAGE): Set<String> =
        TARGET_LANGUAGES.filter { isModelPresent(modelDir(root, source, it)) }.toSet()
}
