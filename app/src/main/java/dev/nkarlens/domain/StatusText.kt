package dev.nkarlens.domain

import android.content.Context
import androidx.annotation.StringRes

/**
 * A user-facing status line as a resource id plus format arguments.
 *
 * Holding the id instead of a formatted string means the line is rendered with
 * the locale current at display time, so an activity recreation after a
 * language switch cannot leave stale copy behind.
 *
 * [parts] are appended after the base text with `" · "` separators, so a
 * composite status (for example "Done · OCR… · Translation…") stays fully
 * resource-backed and is formatted with the display-time locale.
 */
data class StatusText(
    @StringRes val resId: Int,
    val args: List<Any> = emptyList(),
    val parts: List<StatusText> = emptyList(),
) {
    fun format(context: Context): String = buildString {
        append(context.getString(resId, *args.toTypedArray()))
        parts.forEach { part ->
            append(" · ")
            append(part.format(context))
        }
    }
}
