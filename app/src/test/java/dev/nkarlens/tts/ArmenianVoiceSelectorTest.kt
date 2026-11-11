package dev.nkarlens.tts

import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ArmenianVoiceSelectorTest {

    private fun voice(engine: String, name: String, language: String, quality: Int = 0) =
        TtsVoice(engine, name, Locale(language), quality)

    @Test
    fun prefersExplicitVoice() {
        val voices = listOf(
            voice("com.github.olga_yakovleva.rhvoice.android", "Arpi", "hy", 300),
            voice("com.github.olga_yakovleva.rhvoice.android", "Other", "hy", 500),
        )
        val selected = ArmenianVoiceSelector.select(
            voices,
            preferredEngineId = "com.github.olga_yakovleva.rhvoice.android",
            preferredVoiceName = "Arpi",
        )
        assertEquals("Arpi", selected?.name)
    }

    @Test
    fun prefersEasternArmenianOverWestern() {
        val voices = listOf(
            voice("engine.a", "Western", "hyw", 500),
            voice("engine.b", "Eastern", "hy", 100),
        )
        assertEquals("Eastern", ArmenianVoiceSelector.select(voices)?.name)
    }

    @Test
    fun prefersRhvoiceOverOtherEngines() {
        val voices = listOf(
            voice("com.github.olga_yakovleva.rhvoice.android", "Arpi", "hy", 100),
            voice("com.github.espeak.ng", "eSpeak hy", "hy", 500),
        )
        assertEquals("Arpi", ArmenianVoiceSelector.select(voices)?.name)
    }

    @Test
    fun returnsNullWhenNoArmenianVoice() {
        val voices = listOf(voice("engine.a", "Russian", "ru", 500))
        assertNull(ArmenianVoiceSelector.select(voices))
    }

    @Test
    fun prefersEasternWithinPreferredEngineWhenVoiceMissing() {
        val engine = "com.github.olga_yakovleva.rhvoice.android"
        val voices = listOf(
            voice(engine, "Western", "hyw", 500),
            voice(engine, "Eastern", "hy", 100),
        )
        val selected = ArmenianVoiceSelector.select(
            voices,
            preferredEngineId = engine,
            preferredVoiceName = "Missing",
        )
        assertEquals("Eastern", selected?.name)
    }

    @Test
    fun fallsBackWhenPreferredVoiceMissing() {
        val voices = listOf(voice("engine.a", "Eastern", "hy", 500))
        val selected = ArmenianVoiceSelector.select(
            voices,
            preferredEngineId = "missing.engine",
            preferredVoiceName = "Missing",
        )
        assertEquals("Eastern", selected?.name)
    }
}
