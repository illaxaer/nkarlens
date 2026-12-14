package dev.nkarlens.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class AboutTextTest {
    @Test
    fun versionLinePrecedesBody() {
        assertEquals(
            "Версия: 1.4.5\n\nNkarlens — офлайн распознавание.",
            formatAboutMessage("Версия: 1.4.5", "Nkarlens — офлайн распознавание."),
        )
    }

    @Test
    fun blankBodyLeavesOnlyVersionLine() {
        assertEquals(
            "Version: 1.4.5",
            formatAboutMessage("Version: 1.4.5", "  \n"),
        )
    }
}
