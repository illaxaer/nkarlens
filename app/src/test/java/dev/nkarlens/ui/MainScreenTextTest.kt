package dev.nkarlens.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MainScreenTextTest {

    private val ru = MainScreenCopy(
        techOcrFormat = "OCR %1\$s с",
        techTranslateFormat = "Перевод %1\$s с",
        done = "Готово",
        doneFormat = "Готово · %1\$d %2\$s",
        translating = "Перевожу…",
        translatingFormat = "Перевожу %1\$d из %2\$d…",
        blockWord = { n ->
            when (PluralRules.russian(n)) {
                PluralCategory.ONE -> "блок"
                PluralCategory.FEW -> "блока"
                PluralCategory.MANY, PluralCategory.OTHER -> "блоков"
            }
        },
        decimalSeparator = ',',
    )

    private val en = MainScreenCopy(
        techOcrFormat = "OCR %1\$s s",
        techTranslateFormat = "Translation %1\$s s",
        done = "Done",
        doneFormat = "Done · %1\$d %2\$s",
        translating = "Translating…",
        translatingFormat = "Translating %1\$d of %2\$d…",
        blockWord = { n -> if (PluralRules.english(n) == PluralCategory.ONE) "block" else "blocks" },
        decimalSeparator = '.',
    )

    @Test fun techLineFormatsBothPhasesInRussian() {
        assertEquals("OCR 1,1 с · Перевод 51,7 с", TechLine.format(1_100, 51_700, ru))
    }

    @Test fun techLineFormatsBothPhasesInEnglish() {
        assertEquals("OCR 1.1 s · Translation 51.7 s", TechLine.format(1_100, 51_700, en))
    }

    @Test fun techLineOmitsPhaseWithNoTiming() {
        assertEquals("Перевод 51,7 с", TechLine.format(0, 51_700, ru))
        assertEquals("Translation 51.7 s", TechLine.format(0, 51_700, en))
        assertEquals("OCR 1,1 с", TechLine.format(1_100, 0, ru))
        assertEquals("OCR 1.1 s", TechLine.format(1_100, 0, en))
        assertEquals("", TechLine.format(0, 0, ru))
        assertEquals("", TechLine.format(0, 0, en))
    }

    @Test fun techLineRoundsToTenthsWithLocaleSeparator() {
        assertEquals("OCR 1,0 с", TechLine.format(999, 0, ru))
        assertEquals("OCR 1.0 s", TechLine.format(999, 0, en))
        assertEquals("51,7", TechLine.seconds(517, ','))
        assertEquals("51.7", TechLine.seconds(517, '.'))
    }

    @Test fun confidencePillAppearsOnlyBelow85() {
        assertEquals("84%", ConfidenceBadge.text(84))
        assertEquals("0%", ConfidenceBadge.text(0))
        assertNull(ConfidenceBadge.text(85))
        assertNull(ConfidenceBadge.text(99))
    }

    @Test fun doneStatusUsesRussianPlurals() {
        assertEquals("Готово", MainStatus.done(0, ru))
        assertEquals("Готово · 1 блок", MainStatus.done(1, ru))
        assertEquals("Готово · 2 блока", MainStatus.done(2, ru))
        assertEquals("Готово · 5 блоков", MainStatus.done(5, ru))
        assertEquals("Готово · 11 блоков", MainStatus.done(11, ru))
        assertEquals("Готово · 21 блок", MainStatus.done(21, ru))
    }

    @Test fun doneStatusUsesEnglishPlurals() {
        assertEquals("Done", MainStatus.done(0, en))
        assertEquals("Done · 1 block", MainStatus.done(1, en))
        assertEquals("Done · 2 blocks", MainStatus.done(2, en))
        assertEquals("Done · 5 blocks", MainStatus.done(5, en))
        assertEquals("Done · 11 blocks", MainStatus.done(11, en))
        assertEquals("Done · 21 blocks", MainStatus.done(21, en))
    }

    @Test fun translatingStatusShowsDoneOfTotalInBothLanguages() {
        assertEquals("Перевожу 3 из 10…", MainStatus.translating(3, 10, ru))
        assertEquals("Translating 3 of 10…", MainStatus.translating(3, 10, en))
        assertEquals("Перевожу…", MainStatus.translating(0, 0, ru))
        assertEquals("Translating…", MainStatus.translating(0, 0, en))
        assertEquals("Перевожу 10 из 10…", MainStatus.translating(12, 10, ru))
    }

    @Test fun pluralRulesMatchRussianAndEnglish() {
        assertEquals(PluralCategory.ONE, PluralRules.russian(1))
        assertEquals(PluralCategory.FEW, PluralRules.russian(2))
        assertEquals(PluralCategory.MANY, PluralRules.russian(5))
        assertEquals(PluralCategory.MANY, PluralRules.russian(11))
        assertEquals(PluralCategory.ONE, PluralRules.russian(21))
        assertEquals(PluralCategory.FEW, PluralRules.russian(22))
        assertEquals(PluralCategory.MANY, PluralRules.russian(25))
        assertEquals(PluralCategory.ONE, PluralRules.english(1))
        assertEquals(PluralCategory.OTHER, PluralRules.english(0))
        assertEquals(PluralCategory.OTHER, PluralRules.english(2))
        assertEquals(PluralCategory.FEW, PluralRules.forLanguage("ru", 2))
        assertEquals(PluralCategory.OTHER, PluralRules.forLanguage("en", 2))
    }
}
