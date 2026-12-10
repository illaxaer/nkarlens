package dev.nkarlens.domain

/**
 * Armenian is the source language of the app. Mixed Latin/Cyrillic OCR noise
 * and brand-only Latin blocks must not become translation cards or Lens plates.
 * Latin inside a block that also contains Armenian is preserved.
 */
object ArmenianTextFilter {
    fun hasArmenian(text: String): Boolean =
        text.any { it in '\u0531'..'\u0587' }

    /**
     * True when the text contains an actual Armenian word, not just a stray
     * letter left by OCR. Used to decide whether a whole block is worth
     * translating: a Latin/Cyrillic logo with one accidental Armenian letter
     * must pass through, while a mixed block with a real Armenian line must
     * still be translated chunk by chunk.
     */
    fun hasArmenianWord(text: String): Boolean {
        var armenian = 0
        var letters = 0
        for (ch in text) {
            if (!ch.isLetter()) continue
            letters++
            if (ch in '\u0531'..'\u0587') armenian++
        }
        return armenian >= 2 && armenian * 2 >= letters
    }

    /**
     * True when Armenian letters are the dominant script of the text.
     *
     * OCR sometimes leaves a single stray Armenian letter inside a Latin or
     * Cyrillic logo («THE БЫК МЯСНОЙ РЕСТОРАН» reads `... ը ...`), and that one
     * letter used to send the whole block to NMT. Requiring at least two
     * Armenian letters and at least half of all letters keeps real words
     * (`Թեյ`, `Ես`) translatable while passing logos through untouched.
     * Pure Armenian text is always dominant, even a single letter: chunks like
     * `Ա.` in an Armenian sentence are real text, not OCR noise.
     */
    fun isArmenianDominant(text: String): Boolean {
        var armenian = 0
        var letters = 0
        for (ch in text) {
            if (!ch.isLetter()) continue
            letters++
            if (ch in '\u0531'..'\u0587') armenian++
        }
        if (armenian == 0) return false
        if (letters == armenian) return true
        return armenian >= 2 && armenian * 2 >= letters
    }
}
