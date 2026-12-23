package dev.nkarlens.ui

import dev.nkarlens.BuildConfig
import org.junit.Assert.assertEquals
import org.junit.Test

class AppVersionTest {
    @Test
    fun appVersionIsOneFourSix() {
        assertEquals("1.4.6", BuildConfig.VERSION_NAME)
    }
}
