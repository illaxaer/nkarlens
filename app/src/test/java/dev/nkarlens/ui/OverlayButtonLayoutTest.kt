package dev.nkarlens.ui

import dev.nkarlens.ocr.BoundingBox
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OverlayButtonLayoutTest {

    @Test
    fun normalBlockKeepsKnownCenters() {
        val layout = overlayButtonLayout(BoundingBox(0, 0, 100, 100), 1f)
        assertEquals(12f, layout.radius, 0.01f)
        assertEquals(88f, layout.transcribeCx, 0.01f)
        assertEquals(60f, layout.speakCx, 0.01f)
        assertEquals(12f, layout.transcribeCy, 0.01f)
    }

    @Test
    fun tinyBlockShrinksButtonsInsideHeight() {
        val layout = overlayButtonLayout(BoundingBox(0, 0, 60, 10), 1f)
        assertEquals(3.5f, layout.radius, 0.01f)
        assertTrue(layout.transcribeCy + layout.radius <= 10f)
        assertTrue(layout.speakCx - layout.radius >= 0f)
        assertEquals(56.5f, layout.transcribeCx, 0.01f)
        assertEquals(47.75f, layout.speakCx, 0.01f)
    }

    @Test
    fun textAndSpeakerScaleFollowRadius() {
        val layout = overlayButtonLayout(BoundingBox(0, 0, 60, 10), 1f)
        assertEquals(4.025f, layout.textSize, 0.01f)
        assertEquals(2.45f, layout.speakerScale, 0.01f)
    }
}
