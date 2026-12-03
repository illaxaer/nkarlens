package dev.nkarlens.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class UiLanguageTest {

    @Test fun tagsRoundTrip() {
        assertEquals("ru", UiLanguage.RU.tag)
        assertEquals("en", UiLanguage.EN.tag)
        assertEquals(UiLanguage.RU, UiLanguage.fromTag("ru"))
        assertEquals(UiLanguage.EN, UiLanguage.fromTag("en"))
    }

    @Test fun defaultIsRussian() {
        assertEquals(UiLanguage.RU, UiLanguage.DEFAULT)
    }

    @Test fun missingOrUnknownTagsFallBackToRussian() {
        assertEquals(UiLanguage.RU, UiLanguage.fromTag(null))
        assertEquals(UiLanguage.RU, UiLanguage.fromTag(""))
        assertEquals(UiLanguage.RU, UiLanguage.fromTag("de"))
    }

    @Test fun tagLookupIsCaseInsensitive() {
        assertEquals(UiLanguage.EN, UiLanguage.fromTag("EN"))
        assertEquals(UiLanguage.RU, UiLanguage.fromTag("RU"))
    }
}
