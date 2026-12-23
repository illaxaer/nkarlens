package dev.nkarlens.ui

import dev.nkarlens.BuildConfig
import org.junit.Assert.assertEquals
import org.junit.Test

class AppVersionTest {
    @Test
    fun appVersionIsOneFourSeven() {
        assertEquals("1.4.7", BuildConfig.VERSION_NAME)
    }
}
