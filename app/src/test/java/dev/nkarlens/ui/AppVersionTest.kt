package dev.nkarlens.ui

import dev.nkarlens.BuildConfig
import org.junit.Assert.assertEquals
import org.junit.Test

class AppVersionTest {
    @Test
    fun appVersionIsOneFourFive() {
        assertEquals("1.4.5", BuildConfig.VERSION_NAME)
    }
}
