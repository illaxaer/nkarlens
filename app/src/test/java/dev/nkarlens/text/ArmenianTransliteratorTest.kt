package dev.nkarlens.text

import dev.nkarlens.domain.Language
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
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
    fun latinReadableHasNoDiacritics() {
        val cases = mapOf(
            "Հայաստան" to "Hayastan",
            "ծաղիկ" to "tsaghik",
            "ուր" to "ur",
            "Երևան" to "Yerevan",
            "Գագիկ" to "Gagik",
            "Ռուբեն" to "Ruben",
            "Ժաննա" to "Zhanna",
            "Շուշան" to "Shushan",
            "Քրիստինե" to "Kristine",
            "Ղազարյան" to "Ghazaryan",
            "ընկեր" to "ynker",
            "ամենը" to "amen",
        )
        for ((src, expected) in cases) {
            val out = ArmenianTransliterator.transliterate(src, TransliterationTarget.LATIN_READABLE)
            assertEquals(src, expected, out)
            assertTrue(src, out.all { it.code < 128 })
        }
    }

    @Test
    fun languagePicksTarget() {
        assertEquals(TransliterationTarget.RU_PRACTICAL, Language.RU.transliterationTarget())
        assertEquals(TransliterationTarget.LATIN_READABLE, Language.EN.transliterationTarget())
    }

    @Test
    fun languageSupport() {
        assertTrue(Language.EN.supportsTransliteration)
        assertFalse(Language.RU.supportsTransliteration)
    }

    @Test
    fun isoIsTheDefaultTarget() {
        assertEquals(
            ArmenianTransliterator.transliterate("Հայաստան", TransliterationTarget.ISO_9985),
            ArmenianTransliterator.transliterate("Հայաստան"),
        )
    }
}
