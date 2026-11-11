package dev.nkarlens.tts

import java.util.Locale
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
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
        var reinitializeCount = 0
        var lastRequest: TtsRequest? = null
        var speakGate: CompletableDeferred<TtsResult>? = null

        override suspend fun initialize(): TtsInitResult = initResult

        override suspend fun reinitialize(): TtsInitResult {
            reinitializeCount++
            return initialize()
        }

        override fun voices(): List<TtsVoice> = engineVoices

        override suspend fun speak(request: TtsRequest): TtsResult {
            lastRequest = request
            return speakGate?.await() ?: speakResult
        }

        override fun stop() {
            stopCount++
        }

        override fun release() = Unit
    }

    private val rhvoiceEngineId = "com.github.olga_yakovleva.rhvoice.android"

    private fun voice(
        name: String = "Arpi",
        language: String = "hy",
        engineId: String = rhvoiceEngineId,
    ) = TtsVoice(engineId, name, Locale(language))

    private fun controllerWith(engine: FakeEngine) =
        TtsController(TtsEngineRegistry(listOf(engine), FakePreferences()))

    @Test
    fun refreshSetsReady() = runBlocking {
        val controller = controllerWith(FakeEngine(engineVoices = listOf(voice())))

        controller.refresh()

        assertEquals(TtsState.Ready(rhvoiceEngineId, "Arpi"), controller.state.value)
    }

    @Test
    fun speakReturnsSpoken() = runBlocking {
        val controller = controllerWith(FakeEngine(engineVoices = listOf(voice())))
        controller.refresh()

        val result = controller.speak("Hello")

        assertEquals(TtsResult.Spoken, result)
        assertEquals(TtsState.Ready(rhvoiceEngineId, "Arpi"), controller.state.value)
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
        assertEquals(TtsState.Ready(rhvoiceEngineId, "Arpi"), controller.state.value)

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

        assertEquals(TtsState.Ready(rhvoiceEngineId, "Arpi"), controller.state.value)
    }

    @Test
    fun stopWhileSpeakingRestoresReadyAndIgnoresLateResult() = runBlocking {
        val engine = FakeEngine(engineVoices = listOf(voice()))
        val controller = controllerWith(engine)
        controller.refresh()
        val gate = CompletableDeferred<TtsResult>()
        engine.speakGate = gate

        val speaking = launch { controller.speak("Hello") }
        yield()
        assertEquals(TtsState.Speaking, controller.state.value)

        controller.stop()

        assertEquals(1, engine.stopCount)
        assertEquals(TtsState.Ready(rhvoiceEngineId, "Arpi"), controller.state.value)

        gate.complete(TtsResult.Spoken)
        speaking.join()

        // The late engine result must not overwrite the stopped state.
        assertEquals(TtsState.Ready(rhvoiceEngineId, "Arpi"), controller.state.value)
    }

    @Test
    fun refreshWhileSpeakingStopsAndReinitializes() = runBlocking {
        val engine = FakeEngine(engineVoices = listOf(voice()))
        val controller = controllerWith(engine)
        controller.refresh()
        val gate = CompletableDeferred<TtsResult>()
        engine.speakGate = gate

        val speaking = launch { controller.speak("Hello") }
        yield()
        assertEquals(TtsState.Speaking, controller.state.value)

        controller.refresh()

        assertEquals(1, engine.stopCount)
        assertEquals(2, engine.reinitializeCount)
        assertEquals(TtsState.Ready(rhvoiceEngineId, "Arpi"), controller.state.value)

        gate.complete(TtsResult.Spoken)
        speaking.join()

        assertEquals(TtsState.Ready(rhvoiceEngineId, "Arpi"), controller.state.value)
    }

    @Test
    fun selectVoiceWhileSpeakingStopsAndUpdates() = runBlocking {
        // Ranking picks "Ani" (same engine/quality, name order), so selecting
        // "Arpi" during speech genuinely changes the voice.
        val engine = FakeEngine(engineVoices = listOf(voice(name = "Ani"), voice()))
        val controller = controllerWith(engine)
        controller.refresh()
        assertEquals(TtsState.Ready(rhvoiceEngineId, "Ani"), controller.state.value)
        val gate = CompletableDeferred<TtsResult>()
        engine.speakGate = gate

        val speaking = launch { controller.speak("Hello") }
        yield()
        assertEquals(TtsState.Speaking, controller.state.value)

        controller.selectVoice(voice())

        assertEquals(1, engine.stopCount)
        assertEquals(TtsState.Ready(rhvoiceEngineId, "Arpi"), controller.state.value)

        gate.complete(TtsResult.Spoken)
        speaking.join()

        // The in-flight "Ani" result must not revert the new selection.
        assertEquals(TtsState.Ready(rhvoiceEngineId, "Arpi"), controller.state.value)
    }

    @Test
    fun secondSpeakWhileSpeakingReturnsUnavailable() = runBlocking {
        val engine = FakeEngine(engineVoices = listOf(voice()))
        val controller = controllerWith(engine)
        controller.refresh()
        val gate = CompletableDeferred<TtsResult>()
        engine.speakGate = gate

        val first = launch { controller.speak("Hello") }
        yield()
        assertEquals(TtsState.Speaking, controller.state.value)

        val second = controller.speak("Again")

        assertEquals(TtsResult.Unavailable, second)
        assertEquals("Hello", engine.lastRequest?.text)

        gate.complete(TtsResult.Spoken)
        first.join()

        assertEquals(TtsState.Ready(rhvoiceEngineId, "Arpi"), controller.state.value)
    }
}
