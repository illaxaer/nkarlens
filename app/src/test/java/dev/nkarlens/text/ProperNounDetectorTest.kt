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
    fun customNameListIsUsed() {
        val custom = ProperNounDetector(setOf("Տոկիո"))
        assertTrue(custom.isProperNoun("Տոկիո"))
        assertFalse(custom.isProperNoun("Հայաստան".lowercase()))
    }

    @Test
    fun emptyTextIsRejected() {
        assertFalse(detector.isProperNoun("   "))
    }
}
