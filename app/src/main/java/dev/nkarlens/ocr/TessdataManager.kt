package dev.nkarlens.ocr

import android.content.Context
import java.io.File

/**
 * Copies the bundled Calfa Tesseract model into the app's private storage.
 *
 * Tesseract4Android expects `dataDir/tessdata/<language>.traineddata`, and `dataDir` is the
 * app's `filesDir`, not the `tessdata` directory itself.
 */
object TessdataManager {

    private const val ASSET_DIR = "tessdata"
    private const val FILE_NAME = "hye.traineddata"
    private const val MIN_SIZE = 1_000_000L

    fun ensure(context: Context): File {
        val tessdataDir = File(context.filesDir, ASSET_DIR)
        if (!tessdataDir.isDirectory) {
            tessdataDir.mkdirs()
        }

        val target = File(tessdataDir, FILE_NAME)
        if (!target.isFile || target.length() < MIN_SIZE) {
            context.assets.open("$ASSET_DIR/$FILE_NAME").use { input ->
                target.outputStream().use { output ->
                    input.copyTo(output)
                }
            }
        }
        return context.filesDir
    }
}
