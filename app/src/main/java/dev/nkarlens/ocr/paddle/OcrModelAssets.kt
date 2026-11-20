package dev.nkarlens.ocr.paddle

import android.content.Context

class OcrModelAssets(private val context: Context) {
    fun detModel(): ByteArray = readAsset("ocr/det.onnx")
    fun recModel(): ByteArray = readAsset("ocr/rec.onnx")
    fun dict(): List<String> {
        val text = context.assets.open("ocr/calfa_dict.txt").bufferedReader(Charsets.UTF_8).use { it.readText() }
        return text.lineSequence().filter { it.isNotEmpty() }.toList()
    }

    private fun readAsset(path: String): ByteArray =
        context.assets.open(path).use { it.readBytes() }
}
