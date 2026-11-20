package dev.nkarlens.ocr

import android.content.Context
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * Copies the bundled Tesseract models into the app's private storage.
 *
 * Tesseract4Android expects `dataDir/tessdata/<language>.traineddata`, and `dataDir` is the
 * app's `filesDir`, not the `tessdata` directory itself.
 *
 * Every bundled model is copied on its own. The copies are versioned: when a bundled model
 * changes, [MODEL_VERSION] must be bumped so existing installs replace their old files. Each
 * copy is written to a temporary file and then moved into place, so an interrupted copy never
 * leaves a partially written model behind.
 */
object TessdataManager {

    private const val ASSET_DIR = "tessdata"
    private const val MIN_SIZE = 1_000_000L

    /** Bundled models, in Tesseract language order: `hye` first, then `eng`. */
    internal val MODEL_FILES = listOf("hye.traineddata", "eng.traineddata")

    /** Language string passed to Tesseract; matches [MODEL_FILES]. */
    const val OCR_LANGUAGES = "hye+eng"

    /** Bump whenever any bundled `*.traineddata` changes. */
    internal const val MODEL_VERSION = 4

    fun ensure(context: Context): File {
        val tessdataDir = File(context.filesDir, ASSET_DIR)
        if (!tessdataDir.isDirectory && !tessdataDir.mkdirs()) {
            throw IOException("Не удалось создать ${tessdataDir.absolutePath}")
        }

        for (fileName in MODEL_FILES) {
            ensureModel(context, tessdataDir, fileName)
        }
        return context.filesDir
    }

    private fun ensureModel(context: Context, tessdataDir: File, fileName: String) {
        val target = File(tessdataDir, fileName)
        val versionFile = File(tessdataDir, "$fileName.version")
        val installedVersion = versionFile
            .takeIf { it.isFile }
            ?.let { runCatching { it.readText().trim().toIntOrNull() }.getOrNull() }

        if (!needsCopy(target.length(), installedVersion)) {
            return
        }

        val temp = File(tessdataDir, "$fileName.tmp")
        try {
            context.assets.open("$ASSET_DIR/$fileName").use { input ->
                temp.outputStream().use { output ->
                    input.copyTo(output)
                }
            }
            if (temp.length() < MIN_SIZE) {
                throw IOException("Встроенная модель $fileName повреждена")
            }
            Files.move(
                temp.toPath(),
                target.toPath(),
                StandardCopyOption.REPLACE_EXISTING,
            )
            versionFile.writeText(MODEL_VERSION.toString())
        } finally {
            if (temp.exists()) {
                temp.delete()
            }
        }
    }

    internal fun needsCopy(targetSize: Long, installedVersion: Int?): Boolean =
        targetSize < MIN_SIZE || installedVersion != MODEL_VERSION
}
