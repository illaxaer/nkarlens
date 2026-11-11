package dev.nkarlens.domain

/** Target language of the translation. The source language is Armenian in v1. */
enum class Language(val code: String, val displayName: String) {
    RU("ru", "Русский"),
    EN("en", "English"),
    ;

    companion object {
        fun fromCode(code: String): Language =
            entries.firstOrNull { it.code.equals(code, ignoreCase = true) } ?: RU
    }
}
