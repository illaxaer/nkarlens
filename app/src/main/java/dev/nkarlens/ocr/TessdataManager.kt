package dev.nkarlens.ocr

import android.content.Context
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * Copies the bundled Calfa Tesseract model into the app's private storage.
 *
 * Tesseract4Android expects `dataDir/tessdata/<language>.traineddata`, and `dataDir` is the
 * app's `filesDir`, not the `tessdata` directory itself.
 *
 * The copy is versioned: when the bundled model changes, [MODEL_VERSION] must be bumped so
 * existing installs replace their old file. The copy is written to a temporary file and then
 * moved into place, so an interrupted copy never leaves a partially written model behind.
 */
object TessdataManager {

    private const val ASSET_DIR = "tessdata"
    private const val FILE_NAME = "hye.traineddata"
    private const val VERSION_FILE_NAME = "hye.traineddata.version"
    private const val MIN_SIZE = 1_000_000L

    /** Bump whenever the bundled `hye.traineddata` changes. */
    internal const val MODEL_VERSION = 2

    fun ensure(context: Context): File {
        val tessdataDir = File(context.filesDir, ASSET_DIR)
        if (!tessdataDir.isDirectory && !tessdataDir.mkdirs()) {
            throw IOException("Не удалось создать ${tessdataDir.absolutePath}")
        }

        val target = File(tessdataDir, FILE_NAME)
        val versionFile = File(tessdataDir, VERSION_FILE_NAME)
        val installedVersion = versionFile
            .takeIf { it.isFile }
            ?.let { runCatching { it.readText().trim().toIntOrNull() }.getOrNull() }

        if (!needsCopy(target.length(), installedVersion)) {
            return context.filesDir
        }

        val temp = File(tessdataDir, "$FILE_NAME.tmp")
        try {
            context.assets.open("$ASSET_DIR/$FILE_NAME").use { input ->
                temp.outputStream().use { output ->
                    input.copyTo(output)
                }
            }
            if (temp.length() < MIN_SIZE) {
                throw IOException("Встроенная модель $FILE_NAME повреждена")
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
        return context.filesDir
    }

    internal fun needsCopy(targetSize: Long, installedVersion: Int?): Boolean =
        targetSize < MIN_SIZE || installedVersion != MODEL_VERSION
}
