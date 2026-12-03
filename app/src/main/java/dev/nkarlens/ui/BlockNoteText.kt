package dev.nkarlens.ui

import androidx.annotation.StringRes
import dev.nkarlens.R
import dev.nkarlens.translate.BlockTranslator

/**
 * Translator notes are produced without a Context. Map the stable note values
 * to localized resources here, at the UI boundary, so English UI has no
 * hard-coded Russian notes.
 */
object BlockNoteText {

    @StringRes
    fun resId(note: String?): Int? = when (note) {
        BlockTranslator.NOTE_EMPTY -> R.string.note_empty
        BlockTranslator.NOTE_RECEIPT_PARTIAL -> R.string.note_receipt_partial
        BlockTranslator.NOTE_TRANSLATION_UNAVAILABLE -> R.string.note_translation_unavailable
        BlockTranslator.NOTE_TRANSLATION_FAILED -> R.string.note_translation_failed
        BlockTranslator.NOTE_RESTORE_FAILED -> R.string.note_restore_failed
        else -> null
    }
}
