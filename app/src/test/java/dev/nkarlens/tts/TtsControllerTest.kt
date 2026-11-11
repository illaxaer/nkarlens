package dev.nkarlens.tts

import java.util.Locale
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TtsControllerTest {

    private class FakePreferences(
        override var engineId: String? = null,
        override var voiceName: String? = null,
    ) : TtsPreferences

    private class FakeEngine(
        override val id: String = "system",
        override val displayName: String = "System TTS",
        private val engineVoices: List<TtsVoice>,
        var initResult: TtsInitResult = TtsInitResult.Ready,
        var speakResult: TtsResult = TtsResult.Spoken,
    ) : TtsEngine {
        var stopCount = 0
        var lastRequest: TtsRequest? = null

        override suspend fun initialize(): TtsInitResult = initResult

        override fun voices(): List<TtsVoice> = engineVoices

        override suspend fun speak(request: TtsRequest): TtsResult {
            lastRequest = request
            return speakResult
        }

        override fun stop() {
            stopCount++
        }

        override fun release() = Unit
    }

    private fun voice(
        name: String = "Arpi",
        language: String = "hy",
        engineId: String = "com.github.olga_yakovleva.rhvoice.android",
    ) = TtsVoice(engineId, name, Locale(language))

    private fun controllerWith(engine: FakeEngine) =
        TtsController(TtsEngineRegistry(listOf(engine), FakePreferences()))

    @Test
    fun refreshSetsReady() = runBlocking {
        val controller = controllerWith(FakeEngine(engineVoices = listOf(voice())))

        controller.refresh()

        assertEquals(TtsState.Ready("System TTS", "Arpi"), controller.state.value)
    }

    @Test
    fun speakReturnsSpoken() = runBlocking {
        val controller = controllerWith(FakeEngine(engineVoices = listOf(voice())))
        controller.refresh()

        val result = controller.speak("Hello")

        assertEquals(TtsResult.Spoken, result)
        assertEquals(TtsState.Ready("System TTS", "Arpi"), controller.state.value)
    }

    @Test
    fun speakWithoutVoiceReturnsUnavailable() = runBlocking {
        val controller = controllerWith(
            FakeEngine(engineVoices = listOf(voice(name = "Russian", language = "ru"))),
        )
        controller.refresh()

        val result = controller.speak("Hello")

        assertEquals(TtsResult.Unavailable, result)
        assertTrue(controller.state.value is TtsState.MissingVoice)
    }

    @Test
    fun speakErrorSetsErrorState() = runBlocking {
        val engine = FakeEngine(
            engineVoices = listOf(voice()),
            speakResult = TtsResult.Error("boom"),
        )
        val controller = controllerWith(engine)
        controller.refresh()

        val result = controller.speak("Hello")

        assertEquals(TtsResult.Error("boom"), result)
        assertEquals(TtsState.Error("boom"), controller.state.value)
    }

    @Test
    fun stopDelegatesToEngine() = runBlocking {
        val engine = FakeEngine(engineVoices = listOf(voice()))
        val controller = controllerWith(engine)
        controller.refresh()

        controller.stop()

        assertEquals(1, engine.stopCount)
    }

    @Test
    fun failedRefreshBlocksSpeakAndStop() = runBlocking {
        // A failed refresh leaves TtsEngineRegistry.selectedVoice() stale, so the
        // controller must not let it drive speak()/stop() or publish Ready.
        val engine = FakeEngine(engineVoices = listOf(voice()))
        val controller = controllerWith(engine)
        controller.refresh()
        assertEquals(TtsState.Ready("System TTS", "Arpi"), controller.state.value)

        engine.initResult = TtsInitResult.Error("init failed")
        controller.refresh()
        assertTrue(controller.state.value is TtsState.Error)

        val result = controller.speak("Hello")

        assertEquals(TtsResult.Unavailable, result)
        assertNull(engine.lastRequest)

        controller.stop()

        assertEquals(0, engine.stopCount)
        assertTrue(controller.state.value is TtsState.Error)
    }

    @Test
    fun selectVoiceUpdatesState() {
        val engine = FakeEngine(engineVoices = listOf(voice()))
        val controller = controllerWith(engine)

        controller.selectVoice(voice())

        assertEquals(TtsState.Ready("System TTS", "Arpi"), controller.state.value)
    }
}
