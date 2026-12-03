package dev.nkarlens.domain

/**
 * Armenian is the source language of the app. Mixed Latin/Cyrillic OCR noise
 * and brand-only Latin blocks must not become translation cards or Lens plates.
 * Latin inside a block that also contains Armenian is preserved.
 */
object ArmenianTextFilter {
    fun hasArmenian(text: String): Boolean =
        text.any { it in '\u0531'..'\u0587' }
}
