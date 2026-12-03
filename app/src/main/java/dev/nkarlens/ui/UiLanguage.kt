package dev.nkarlens.ui

/** Interface language stored independently of the translation target. */
enum class UiLanguage(val tag: String) {
    RU("ru"),
    EN("en"),
    ;

    companion object {
        val DEFAULT = RU

        fun fromTag(tag: String?): UiLanguage =
            entries.firstOrNull { it.tag.equals(tag, ignoreCase = true) } ?: DEFAULT
    }
}
