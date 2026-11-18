package dev.nkarlens.text

import org.junit.Assert.assertEquals
import org.junit.Test

class ArmenianTransliteratorTest {

    @Test
    fun isoGoldenWords() {
        assertEquals(
            "Hayastan",
            ArmenianTransliterator.transliterate("Հայաստան", TransliterationTarget.ISO_9985),
        )
        assertEquals(
            "çaġik",
            ArmenianTransliterator.transliterate("ծաղիկ", TransliterationTarget.ISO_9985),
        )
        assertEquals(
            "owr",
            ArmenianTransliterator.transliterate("ուր", TransliterationTarget.ISO_9985),
        )
        assertEquals(
            "ev",
            ArmenianTransliterator.transliterate("և", TransliterationTarget.ISO_9985),
        )
        assertEquals(
            "t\u2018e",
            ArmenianTransliterator.transliterate("թե", TransliterationTarget.ISO_9985),
        )
        assertEquals(
            "p\u2018",
            ArmenianTransliterator.transliterate("փ", TransliterationTarget.ISO_9985),
        )
    }

    @Test
    fun ruPracticalGoldenWords() {
        assertEquals(
            "Хайастан",
            ArmenianTransliterator.transliterate("Հայաստան", TransliterationTarget.RU_PRACTICAL),
        )
        assertEquals(
            "жам",
            ArmenianTransliterator.transliterate("ժամ", TransliterationTarget.RU_PRACTICAL),
        )
        assertEquals(
            "джур",
            ArmenianTransliterator.transliterate("ջուր", TransliterationTarget.RU_PRACTICAL),
        )
        assertEquals(
            "барев",
            ArmenianTransliterator.transliterate("բարև", TransliterationTarget.RU_PRACTICAL),
        )
        assertEquals(
            "хот",
            ArmenianTransliterator.transliterate("խոտ", TransliterationTarget.RU_PRACTICAL),
        )
    }

    @Test
    fun casePropagationWordInitial() {
        assertEquals(
            "Yerevan",
            ArmenianTransliterator.transliterate("Երևան", TransliterationTarget.ISO_9985),
        )
        assertEquals(
            "Ереван",
            ArmenianTransliterator.transliterate("Երևան", TransliterationTarget.RU_PRACTICAL),
        )
    }

    @Test
    fun nonArmenianPassesThrough() {
        assertEquals(
            "12.5 ֏ A12",
            ArmenianTransliterator.transliterate("12.5 ֏ A12", TransliterationTarget.ISO_9985),
        )
        assertEquals(
            "12.5 ֏ A12",
            ArmenianTransliterator.transliterate("12.5 ֏ A12", TransliterationTarget.RU_PRACTICAL),
        )
    }

    @Test
    fun isoIsTheDefaultTarget() {
        assertEquals(
            ArmenianTransliterator.transliterate("Հայաստան", TransliterationTarget.ISO_9985),
            ArmenianTransliterator.transliterate("Հայաստան"),
        )
    }
}
