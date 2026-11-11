package dev.nkarlens.tts

import java.util.Locale
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class TtsEngineRegistryTest {

    private class FakePreferences(
        override var engineId: String? = null,
        override var voiceName: String? = null,
    ) : TtsPreferences

    private class FakeEngine(
        override val id: String,
        override val displayName: String,
        private val engineVoices: List<TtsVoice>,
        private val initResult: TtsInitResult = TtsInitResult.Ready,
    ) : TtsEngine {
        var released = false
        var reinitializeCount = 0

        override suspend fun initialize(): TtsInitResult = initResult

        override suspend fun reinitialize(): TtsInitResult {
            reinitializeCount++
            return initialize()
        }

        override fun voices(): List<TtsVoice> = engineVoices

        override suspend fun speak(request: TtsRequest): TtsResult = TtsResult.Unavailable

        override fun stop() = Unit

        override fun release() {
            released = true
        }
    }

    private fun voice(engineId: String, name: String, language: String = "hy", quality: Int = 0) =
        TtsVoice(engineId, name, Locale(language), quality)

    private val rhvoiceEngineId = "com.github.olga_yakovleva.rhvoice.android"
    private val espeakEngineId = "com.github.espeak.ng"

    @Test
    fun selectsBestVoiceOnRefresh() = runBlocking {
        // RHVoice voice on our "system" implementation, eSpeak voice on another one:
        // selection must match on TtsVoice.engineId, never on TtsEngine.id.
        val system = FakeEngine(
            id = "system",
            displayName = "System TTS",
            engineVoices = listOf(voice(rhvoiceEngineId, "Arpi", quality = 300)),
        )
        val espeak = FakeEngine(
            id = "espeak",
            displayName = "eSpeak NG",
            engineVoices = listOf(voice(espeakEngineId, "Armenian", quality = 500)),
        )
        val registry = TtsEngineRegistry(listOf(system, espeak), FakePreferences())

        val state = registry.refresh()

        assertEquals(TtsState.Ready(rhvoiceEngineId, "Arpi"), state)
        assertEquals("Arpi", registry.selectedVoice()?.name)
        assertSame(system, registry.engineFor(registry.selectedVoice()!!))
    }

    @Test
    fun persistsExplicitChoice() {
        val preferences = FakePreferences()
        val chosen = voice(espeakEngineId, "Armenian")
        val registry = TtsEngineRegistry(
            listOf(FakeEngine("espeak", "eSpeak NG", listOf(chosen))),
            preferences,
        )

        registry.selectVoice(chosen)

        assertEquals(espeakEngineId, preferences.engineId)
        assertEquals("Armenian", preferences.voiceName)
        assertEquals(chosen, registry.selectedVoice())
    }

    @Test
    fun restoresPersistedChoice() = runBlocking {
        val preferences = FakePreferences(engineId = espeakEngineId, voiceName = "Western")
        val system = FakeEngine(
            id = "system",
            displayName = "System TTS",
            engineVoices = listOf(voice(rhvoiceEngineId, "Arpi", quality = 300)),
        )
        val espeak = FakeEngine(
            id = "espeak",
            displayName = "eSpeak NG",
            engineVoices = listOf(voice(espeakEngineId, "Western", quality = 100)),
        )
        val registry = TtsEngineRegistry(listOf(system, espeak), preferences)

        val state = registry.refresh()

        assertEquals(TtsState.Ready(espeakEngineId, "Western"), state)
        assertEquals("Western", registry.selectedVoice()?.name)
    }

    @Test
    fun fallsBackWhenPersistedVoiceDisappears() = runBlocking {
        val preferences = FakePreferences(engineId = "gone.engine", voiceName = "Gone")
        val system = FakeEngine(
            id = "system",
            displayName = "System TTS",
            engineVoices = listOf(voice(rhvoiceEngineId, "Arpi", quality = 300)),
        )
        val registry = TtsEngineRegistry(listOf(system), preferences)

        val state = registry.refresh()

        assertEquals(TtsState.Ready(rhvoiceEngineId, "Arpi"), state)
        assertEquals(rhvoiceEngineId, preferences.engineId)
        assertEquals("Arpi", preferences.voiceName)
    }

    @Test
    fun refreshReinitializesEngines() = runBlocking {
        val engine = FakeEngine(
            id = "system",
            displayName = "System TTS",
            engineVoices = listOf(voice(rhvoiceEngineId, "Arpi")),
        )
        val registry = TtsEngineRegistry(listOf(engine), FakePreferences())

        registry.refresh()
        registry.refresh()

        assertEquals(2, engine.reinitializeCount)
    }

    @Test
    fun availableVoicesContainsOnlyArmenianVoices() = runBlocking {
        val registry = TtsEngineRegistry(
            listOf(
                FakeEngine(
                    id = "system",
                    displayName = "System TTS",
                    engineVoices = listOf(
                        voice(rhvoiceEngineId, "Arpi"),
                        voice(rhvoiceEngineId, "Russian", language = "ru"),
                    ),
                ),
            ),
            FakePreferences(),
        )

        registry.refresh()

        assertEquals(listOf("Arpi"), registry.availableVoices().map { it.name })
    }

    @Test
    fun reportsMissingVoice() = runBlocking {
        val registry = TtsEngineRegistry(
            listOf(
                FakeEngine(
                    id = "system",
                    displayName = "System TTS",
                    engineVoices = listOf(voice(rhvoiceEngineId, "Russian", language = "ru")),
                ),
            ),
            FakePreferences(),
        )

        val state = registry.refresh()

        assertTrue(state is TtsState.MissingVoice)
        assertNull(registry.selectedVoice())
    }
}
