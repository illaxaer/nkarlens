package dev.nkarlens.text

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ProperNounDetectorTest {

    private val detector = ProperNounDetector()

    @Test
    fun knownNameAsWholeBlockMatches() {
        assertTrue(detector.isProperNoun("Հայաստան"))
    }

    @Test
    fun sentenceInitialTokenNeverTriggersHeuristic() {
        // "Նա" is sentence-initial (uppercase Armenian, length 2) and "Երևանում" is an
        // inflected form of a known name, so nothing in the block is flagged.
        assertFalse(detector.isProperNoun("Նա Երևանում ապրում է"))
    }

    @Test
    fun knownNameMidSentenceMatches() {
        assertTrue(detector.isProperNoun("Ես Գագիկի հետ եմ"))
    }

    @Test
    fun heuristicMidSentenceUppercaseTokenMatches() {
        assertTrue(detector.isProperNoun("դա Կարեն է"))
    }

    @Test
    fun listMatchIsCaseInsensitive() {
        assertTrue(detector.isProperNoun("Սա հայաստան է"))
    }

    @Test
    fun sentenceBoundaryResetsSentenceInitial() {
        // "Ահա" starts the text and "Նա" follows "։", so neither triggers the heuristic.
        assertFalse(detector.isProperNoun("Ահա։ Նա եկավ"))
    }

    @Test
    fun lineInitialTokenNeverTriggersHeuristic() {
        // OcrBlock.text joins lines with "\n", so "Այսօր" is sentence-initial
        // (first word of its line) and must not trigger the heuristic.
        assertFalse(detector.isProperNoun("Բարի լույս\nԱյսօր արևոտ է"))
    }

    @Test
    fun lineInitialKnownNameStillMatches() {
        // Line-initial proper nouns are still caught by rule 1 list matching.
        assertTrue(detector.isProperNoun("Բարի լույս\nՀայաստան"))
    }

    @Test
    fun customNameListIsUsed() {
        val custom = ProperNounDetector(setOf("Տոկիո"))
        assertTrue(custom.isProperNoun("Տոկիո"))
        assertFalse(custom.isProperNoun("Հայաստան".lowercase()))
    }

    @Test
    fun allCapsSignageIsNotProperNoun() {
        assertFalse(detector.isProperNoun("ԿԱՇԱ ԱՎԵԼ"))
    }

    @Test
    fun titleCasePhraseIsNotProperNoun() {
        // A menu/receipt line with every word capitalized is not a name.
        assertFalse(detector.isProperNoun("Խինկալի Խաշած"))
    }

    @Test
    fun politeCapitalizedPronounIsNotProperNoun() {
        assertFalse(detector.isProperNoun("Կրկին սպասում ենք Ձեզ"))
    }

    @Test
    fun blockWithDigitsIsNotProperNoun() {
        // A noisy receipt line mixes a capitalized word with prices and codes.
        assertFalse(
            detector.isProperNoun("Պատվեր Խ 052 2 ԱԱՀ ԱՐՈ ԱՅԵՆ հինկալի Խաշած 3"),
        )
    }

    @Test
    fun emptyTextIsRejected() {
        assertFalse(detector.isProperNoun("   "))
    }
}
