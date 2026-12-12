package dev.nkarlens.lens

import org.junit.Assert.assertEquals
import org.junit.Test

class LensStartupGateTest {

    @Test
    fun retriesEveryIntervalUntilText() {
        var now = 0L
        val gate = LensStartupGate(retryIntervalMs = 1500, nowMs = { now })
        assertEquals(StartupDecision.OCR_STARTUP, gate.decide(false))
        now = 1000
        assertEquals(StartupDecision.SKIP, gate.decide(false))
        now = 1500
        assertEquals(StartupDecision.OCR_STARTUP, gate.decide(false))
    }

    @Test
    fun textAppearanceEntersNormalOnce() {
        var now = 0L
        val gate = LensStartupGate(nowMs = { now })
        gate.decide(false)
        now = 2000
        assertEquals(StartupDecision.ENTER_NORMAL, gate.decide(true))
        assertEquals(StartupDecision.NORMAL, gate.decide(true))
        assertEquals(StartupDecision.NORMAL, gate.decide(false))
    }

}
