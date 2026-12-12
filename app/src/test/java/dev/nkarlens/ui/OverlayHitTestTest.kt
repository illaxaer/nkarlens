package dev.nkarlens.ui

import dev.nkarlens.domain.BlockStrategy
import dev.nkarlens.domain.LensOverlayItem
import dev.nkarlens.ocr.BoundingBox
import dev.nkarlens.ocr.OcrWord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OverlayHitTestTest {

    private val strategy = BlockStrategy.NMT_ONLY

    private fun item(
        bbox: BoundingBox,
        words: List<OcrWord> = emptyList(),
    ) = LensOverlayItem(
        id = 1,
        bbox = bbox,
        words = words,
        originalText = "orig",
        translatedText = "trans",
        strategy = strategy,
        isProperNoun = false,
    )

    // DF2: tap inside a word's bbox now resolves to the enclosing block (no word
    // hit-test), so translation is always triggered for any text tap.
    @Test
    fun pointInsideWordBboxReturnsBlock() {
        val word = OcrWord("hello", 90, BoundingBox(10, 10, 40, 30))
        val it = item(BoundingBox(0, 0, 100, 100), listOf(word))
        val transform = Transform(1f, 0f, 0f)
        val target = OverlayView.findTapped(15f, 15f, 100, 100, listOf(it), transform)
        assertTrue(target is OverlayView.TapTarget.Block)
        assertEquals(it, (target as OverlayView.TapTarget.Block).item)
    }

    @Test
    fun pointInsideBlockButNotWordReturnsBlock() {
        val word = OcrWord("hello", 90, BoundingBox(10, 10, 40, 30))
        val it = item(BoundingBox(0, 0, 100, 100), listOf(word))
        val transform = Transform(1f, 0f, 0f)
        val target = OverlayView.findTapped(50f, 50f, 100, 100, listOf(it), transform)
        assertTrue(target is OverlayView.TapTarget.Block)
    }

    // DF2 preserved: transcribe button still wins over the block body.
    @Test
    fun pointOnTopRightCircleReturnsTranscribeEvenOverlappingWord() {
        val word = OcrWord("hello", 90, BoundingBox(70, 0, 95, 20))
        val it = item(BoundingBox(0, 0, 100, 100), listOf(word))
        val transform = Transform(1f, 0f, 0f)
        val target = OverlayView.findTapped(84f, 16f, 100, 100, listOf(it), transform)
        assertTrue(target is OverlayView.TapTarget.Transcribe)
    }

    @Test
    fun pointOutsideEverythingReturnsNull() {
        val word = OcrWord("hello", 90, BoundingBox(10, 10, 40, 30))
        val it = item(BoundingBox(0, 0, 100, 100), listOf(word))
        val transform = Transform(1f, 0f, 0f)
        val target = OverlayView.findTapped(200f, 200f, 100, 100, listOf(it), transform)
        assertNull(target)
    }

    // DF2: a word sitting in a fill-transform cropped margin now resolves to its
    // block (the word hit-test is gone), but the block still registers.
    @Test
    fun fillTransformCroppedMarginWordResolvesToBlock() {
        val transform = CoordinateMapper.fillTransform(640, 480, 320, 320)
        val word = OcrWord("edge", 90, BoundingBox(560, 100, 600, 120))
        val it = item(BoundingBox(560, 100, 600, 120), listOf(word))
        // view right edge maps back into the cropped margin
        val target = OverlayView.findTapped(320f, 66.6667f, 320, 320, listOf(it), transform)
        assertTrue(target is OverlayView.TapTarget.Block)
    }

    @Test
    fun pointOnDrawnTranscribeCircleReturnsTranscribe() {
        val it = item(BoundingBox(0, 0, 100, 100))
        val transform = Transform(1f, 0f, 0f)
        val target = OverlayView.findTapped(84f, 16f, 100, 100, listOf(it), transform)
        assertTrue(target is OverlayView.TapTarget.Transcribe)
    }

    @Test
    fun transliterationDisabledMakesTCircleBody() {
        val it = item(BoundingBox(0, 0, 100, 100))
        val transform = Transform(1f, 0f, 0f)
        val target = OverlayView.findTapped(
            84f, 16f, 100, 100, listOf(it), transform,
            transliterationEnabled = false,
        )
        assertTrue(target is OverlayView.TapTarget.Block)
    }

    @Test
    fun pointOnSpeakerCircleReturnsSpeakNotTranscribe() {
        val it = item(BoundingBox(0, 0, 100, 100))
        val transform = Transform(1f, 0f, 0f)
        val target = OverlayView.findTapped(60f, 12f, 100, 100, listOf(it), transform)
        assertTrue(target is OverlayView.TapTarget.Button)
    }

    @Test
    fun pointOnTranscribeCircleReturnsTranscribe() {
        val it = item(BoundingBox(0, 0, 100, 100))
        val transform = Transform(1f, 0f, 0f)
        val target = OverlayView.findTapped(88f, 12f, 100, 100, listOf(it), transform)
        assertTrue(target is OverlayView.TapTarget.Transcribe)
    }

    @Test
    fun tinyBlockHitTargetIsAtLeastEightDp() {
        val it = item(BoundingBox(0, 0, 60, 10))
        val transform = Transform(1f, 0f, 0f)
        // Visual T circle has radius 3.5 here; this point is 4.5 away from its
        // centre, so it needs the 8dp minimum hit radius to register.
        val target = OverlayView.findTapped(61f, 3.5f, 100, 100, listOf(it), transform)
        assertTrue(target is OverlayView.TapTarget.Transcribe)
    }

    @Test
    fun tinyBlockButtonsStayInsideAndBodyTapStillWorks() {
        val it = item(BoundingBox(0, 0, 60, 10))
        val transform = Transform(1f, 0f, 0f)
        val transcribe = OverlayView.findTapped(56.5f, 3.5f, 100, 100, listOf(it), transform)
        assertTrue(transcribe is OverlayView.TapTarget.Transcribe)
        val body = OverlayView.findTapped(20f, 5f, 100, 100, listOf(it), transform)
        assertTrue(body is OverlayView.TapTarget.Block)
        assertNull(OverlayView.findTapped(84f, 16f, 100, 100, listOf(it), transform))
    }
}
