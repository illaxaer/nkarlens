package dev.nkarlens.ui

import java.util.Locale

data class MainScreenCopy(
    val techOcrFormat: String,
    val techTranslateFormat: String,
    val done: String,
    val doneFormat: String,
    val translating: String,
    val translatingFormat: String,
    val blockWord: (Int) -> String,
    val decimalSeparator: Char,
)

enum class PluralCategory { ONE, FEW, MANY, OTHER }

object PluralRules {

    fun russian(n: Int): PluralCategory {
        val mod10 = n % 10
        val mod100 = n % 100
        return when {
            mod10 == 1 && mod100 != 11 -> PluralCategory.ONE
            mod10 in 2..4 && mod100 !in 12..14 -> PluralCategory.FEW
            else -> PluralCategory.MANY
        }
    }

    fun english(n: Int): PluralCategory =
        if (n == 1) PluralCategory.ONE else PluralCategory.OTHER

    fun forLanguage(languageTag: String, n: Int): PluralCategory =
        if (languageTag.startsWith("en", ignoreCase = true)) english(n) else russian(n)
}

object TechLine {

    data class Data(val ocrTenths: Int?, val translateTenths: Int?)

    fun of(ocrMs: Long, translateMs: Long): Data =
        Data(tenths(ocrMs), tenths(translateMs))

    private fun tenths(ms: Long): Int? =
        if (ms > 0) Math.round(ms / 100.0).toInt() else null

    fun seconds(tenths: Int, decimalSeparator: Char): String =
        "${tenths / 10}$decimalSeparator${tenths % 10}"

    fun format(ocrMs: Long, translateMs: Long, copy: MainScreenCopy): String {
        val data = of(ocrMs, translateMs)
        val parts = mutableListOf<String>()
        data.ocrTenths?.let {
            parts += String.format(
                Locale.ROOT,
                copy.techOcrFormat,
                seconds(it, copy.decimalSeparator),
            )
        }
        data.translateTenths?.let {
            parts += String.format(
                Locale.ROOT,
                copy.techTranslateFormat,
                seconds(it, copy.decimalSeparator),
            )
        }
        return parts.joinToString(" · ")
    }
}

object ConfidenceBadge {

    const val SHOW_BELOW: Int = 85

    fun text(confidence: Int): String? =
        if (confidence in 0 until SHOW_BELOW) "$confidence%" else null
}

object MainStatus {

    fun done(blockCount: Int, copy: MainScreenCopy): String =
        if (blockCount == 0) {
            copy.done
        } else {
            String.format(
                Locale.ROOT,
                copy.doneFormat,
                blockCount,
                copy.blockWord(blockCount),
            )
        }

    fun translating(done: Int, total: Int, copy: MainScreenCopy): String {
        if (total <= 0) return copy.translating
        val clamped = done.coerceIn(0, total)
        return String.format(Locale.ROOT, copy.translatingFormat, clamped, total)
    }
}
