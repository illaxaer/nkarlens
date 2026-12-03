package dev.nkarlens.ui

import android.content.Context
import androidx.annotation.StringRes

/**
 * A user-facing status line as a resource id plus format arguments.
 *
 * Holding the id instead of a formatted string means the line is rendered with
 * the locale current at display time, so an activity recreation after a
 * language switch cannot leave stale copy behind.
 */
data class StatusText(
    @StringRes val resId: Int,
    val args: List<Any> = emptyList(),
) {
    fun format(context: Context): String = context.getString(resId, *args.toTypedArray())
}
