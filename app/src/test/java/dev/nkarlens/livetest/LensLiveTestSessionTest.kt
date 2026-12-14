package dev.nkarlens.livetest

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LensLiveTestSessionTest {
    @Test
    fun jsonEscapesQuotesBackslashesAndNewlines() {
        val session = LensLiveTestSession(
            mode = "injected",
            photo = "a\"b\\c\n",
            device = "H4493",
            app = "1.4.0",
            startMs = 0L,
            nowMs = { 0L },
        )
        val json = session.toJson("pass")
        assertTrue(json.contains("\"photo\":\"a\\\"b\\\\c\\n\""))
    }

    @Test
    fun timingsAndLinesAreRecorded() {
        var now = 0L
        val session = LensLiveTestSession(
            mode = "injected",
            photo = "photo.jpg",
            device = "H4493",
            app = "1.4.0",
            startMs = 0L,
            nowMs = { now },
        )
        now = 5
        session.ocrStarted()
        now = 10
        session.frame(1, 12.5)
        now = 20
        session.detected(3, 40)
        now = 30
        session.lineRecognized("Բարև", armenian = true)
        now = 250
        session.ocrDone(2, listOf("Բարև"))
        now = 300
        session.firstText()

        val json = session.toJson("pass")
        assertTrue(json.contains("\"firstOcrMs\":5"))
        assertTrue(json.contains("\"firstFrameMs\":10"))
        assertTrue(json.contains("\"firstDetectionMs\":20"))
        assertTrue(json.contains("\"firstArmenianMs\":30"))
        assertTrue(json.contains("\"recMs\":230"))
        assertTrue(json.contains("\"firstTextMs\":300"))
        assertTrue(json.contains("\"lines\":[\"Բարև\"]"))
    }

    @Test
    fun firstTextIsRecordedOnce() {
        var now = 10L
        val session = LensLiveTestSession(
            mode = "camera",
            photo = null,
            device = "H4493",
            app = "1.4.0",
            startMs = 0L,
            nowMs = { now },
        )
        session.firstText()
        now = 20
        session.firstText()

        val json = session.toJson("pass")
        assertTrue(json.contains("\"firstTextMs\":10"))
        assertEquals(1, Regex("\"name\":\"first_text\"").findAll(json).count())
    }

    @Test
    fun negativeElapsedIsClampedToZero() {
        val session = LensLiveTestSession(
            mode = "injected",
            photo = null,
            device = "H4493",
            app = "1.4.0",
            startMs = 100L,
            nowMs = { 0L },
        )
        assertEquals(0L, session.elapsedMs())
    }
}
