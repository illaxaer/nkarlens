package dev.nkarlens.ui

import dev.nkarlens.R
import dev.nkarlens.translate.BlockTranslator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BlockNoteTextTest {

    @Test fun mapsTranslatorNotesToLocalizedResources() {
        assertEquals(R.string.note_empty, BlockNoteText.resId(BlockTranslator.NOTE_EMPTY))
        assertEquals(
            R.string.note_receipt_partial,
            BlockNoteText.resId(BlockTranslator.NOTE_RECEIPT_PARTIAL),
        )
        assertEquals(
            R.string.note_translation_unavailable,
            BlockNoteText.resId(BlockTranslator.NOTE_TRANSLATION_UNAVAILABLE),
        )
        assertEquals(
            R.string.note_translation_failed,
            BlockNoteText.resId(BlockTranslator.NOTE_TRANSLATION_FAILED),
        )
        assertEquals(
            R.string.note_restore_failed,
            BlockNoteText.resId(BlockTranslator.NOTE_RESTORE_FAILED),
        )
    }

    @Test fun unknownOrMissingNoteHasNoResource() {
        assertNull(BlockNoteText.resId(null))
        assertNull(BlockNoteText.resId("custom note"))
    }
}
