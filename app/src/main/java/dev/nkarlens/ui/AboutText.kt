package dev.nkarlens.ui

/**
 * Builds the About dialog body: a localized version line, then the long notice.
 *
 * A blank body (for example an empty translation) must not leave a trailing
 * blank line after the version.
 */
internal fun formatAboutMessage(versionLine: String, body: String): String =
    listOf(versionLine, body)
        .filter { it.isNotBlank() }
        .joinToString("\n\n")
