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

/**
 * Which text the main status row shows, derived from the UiState snapshot.
 * Kept as data so tests can pin the rule without string formatting.
 */
sealed interface MainStatusText {
    data class FullPass(val done: Int, val total: Int) : MainStatusText
    data object PerCard : MainStatusText
    data class Done(val blockCount: Int) : MainStatusText
    data object FromState : MainStatusText
}

/**
 * Pure view-state for the main status row: text choice, "settled" dot and
 * retry visibility. No Android imports so the rule is testable on the JVM
 * (same seam as [MainStatus] / [AppBarPresentation]).
 *
 * Rules:
 * - A selective pass (single-block retry or edit commit) translates a subset,
 *   so full-pass "done of total" counts would be misleading — show plain
 *   «Перевожу…» instead.
 * - An accurate pass («Точнее») runs without busy; without this rule the row
 *   would already show Done with a green dot mid-flight.
 * - The settled dot requires no accurate pass in flight.
 * - Retry is offered for recoverable errors and for the 0-block no-text
 *   outcome, so the user can retry the same photo.
 */
object MainStatusRow {

    data class Input(
        val busy: Boolean,
        val selectivePass: Boolean,
        val translatingIds: Set<Int>,
        val accurateBlockId: Int?,
        val blockCount: Int,
        val error: String?,
        val hasImage: Boolean,
        val noText: Boolean,
    )

    data class Output(
        val text: MainStatusText,
        val done: Boolean,
        val retryVisible: Boolean,
    )

    fun of(input: Input): Output {
        val accurateInFlight = input.accurateBlockId != null
        val settled = !input.busy &&
            input.error == null &&
            input.blockCount > 0 &&
            input.hasImage &&
            !accurateInFlight
        val text = when {
            input.busy && input.selectivePass && input.translatingIds.isNotEmpty() ->
                MainStatusText.PerCard
            input.busy && input.translatingIds.isNotEmpty() ->
                MainStatusText.FullPass(
                    (input.blockCount - input.translatingIds.size + 1)
                        .coerceIn(1, input.blockCount),
                    input.blockCount,
                )
            accurateInFlight -> MainStatusText.PerCard
            settled -> MainStatusText.Done(input.blockCount)
            else -> MainStatusText.FromState
        }
        return Output(
            text = text,
            done = settled,
            retryVisible = input.error != null || (input.noText && input.hasImage),
        )
    }
}
