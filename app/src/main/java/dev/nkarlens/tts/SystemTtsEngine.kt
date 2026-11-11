package dev.nkarlens.tts

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout
import kotlin.coroutines.resume

/**
 * [TtsEngine] backed by the platform `android.speech.tts.TextToSpeech`.
 *
 * `initialize()` and `speak()` suspend until the platform reports progress,
 * because `TextToSpeech` answers only asynchronously. `stop()` and `release()`
 * resume any pending continuation with [TtsResult.Unavailable] exactly once;
 * callbacks for other utterances and callbacks after release are ignored.
 *
 * All mutable state (`tts`, `initialized`, `released`, `initToken`,
 * `pending`, `pendingUtteranceId`) is guarded by [lock]: the platform
 * delivers `onInit` and `UtteranceProgressListener` callbacks on its own
 * threads, while every public operation appears atomic to the caller.
 *
 * [voices] exposes only voices that need no network connection, so the layer
 * keeps its fully-offline guarantee even though a TTS engine app may hold the
 * `INTERNET` permission itself.
 */
class SystemTtsEngine(context: Context) : TtsEngine {

    override val id: String = "system"

    override val displayName: String = "Системный TTS"

    /** Application context only — an Activity must never be retained. */
    private val context: Context = context.applicationContext

    /** Guards every mutable field; see the class doc. */
    private val lock = Any()

    /**
     * Serializes [initialize] attempts: concurrent callers wait for the
     * in-flight attempt instead of detaching its instance and token, and
     * share its outcome once it finishes.
     */
    private val initMutex = Mutex()

    private var tts: TextToSpeech? = null

    private var initialized: Boolean = false

    private var released: Boolean = false

    /**
     * Identifies the [initialize] attempt that is awaiting `onInit`. A late
     * callback from a timed-out, failed or released attempt carries another
     * token and is ignored instead of touching the current state.
     */
    private var initToken: Any? = null

    /** Continuation of the in-flight [speak]; resumed at most once. */
    private var pending: CancellableContinuation<TtsResult>? = null

    /** [TtsRequest.utteranceId] that owns [pending]. */
    private var pendingUtteranceId: String? = null

    private val utteranceListener = object : UtteranceProgressListener() {
        override fun onStart(utteranceId: String?) = Unit

        override fun onDone(utteranceId: String?) =
            completeUtterance(utteranceId, TtsResult.Spoken)

        override fun onError(utteranceId: String?) =
            completeUtterance(utteranceId, TtsResult.Error(SYNTH_FAILED_MESSAGE))

        override fun onError(utteranceId: String?, errorCode: Int) =
            completeUtterance(utteranceId, TtsResult.Error(SYNTH_FAILED_MESSAGE))

        override fun onStop(utteranceId: String?, interrupted: Boolean) =
            completeUtterance(utteranceId, TtsResult.Unavailable)
    }

    /**
     * Creates the platform engine and waits for `onInit`, capped at
     * [INIT_TIMEOUT_MS]. A timeout shuts the half-created instance down and
     * returns [TtsInitResult.Unavailable]; a `TextToSpeech.ERROR` status maps
     * to [TtsInitResult.Unavailable] with a readable reason.
     *
     * Attempts are serialized by [initMutex]: a concurrent caller waits for
     * the in-flight attempt and then shares its outcome — an already
     * initialized engine returns [TtsInitResult.Ready] without being
     * recreated — so two attempts can never detach each other's instance or
     * token. After [release] this reports [TtsInitResult.Unavailable] and
     * never creates another instance.
     */
    override suspend fun initialize(): TtsInitResult = initMutex.withLock {
        synchronized(lock) {
            if (released) return TtsInitResult.Unavailable(RELEASED_MESSAGE)
            if (initialized) return TtsInitResult.Ready
        }
        initializeLocked()
    }

    /**
     * Tears the current instance down and initializes a fresh one, so a
     * changed default engine or a newly installed voice is visible without a
     * process restart.
     *
     * A pending [speak] is resumed with [TtsResult.Unavailable] before the old
     * instance shuts down, mirroring [stop]. The attempt stays under
     * [initMutex], so it cannot race [initialize] or another [reinitialize].
     * After [release] this reports [TtsInitResult.Unavailable] and never
     * creates another instance.
     */
    override suspend fun reinitialize(): TtsInitResult = initMutex.withLock {
        val (old, active) = synchronized(lock) {
            if (released) return TtsInitResult.Unavailable(RELEASED_MESSAGE)
            val instance = tts
            tts = null
            initialized = false
            initToken = null
            val continuation = pending
            pending = null
            pendingUtteranceId = null
            instance to continuation
        }
        old?.stop()
        active?.resume(TtsResult.Unavailable)
        old?.shutdown()
        initializeLocked()
    }

    /**
     * The actual instance creation; [initMutex] must already be held.
     *
     * A leftover instance from a previous failed attempt is shut down first.
     * The token guard makes a late `onInit` from this attempt a no-op once the
     * attempt timed out, was superseded, or the engine was released.
     */
    private suspend fun initializeLocked(): TtsInitResult {
        val stale = synchronized(lock) {
            val previous = tts
            tts = null
            initToken = null
            previous
        }
        stale?.shutdown()

        val token = Any()
        return try {
            withTimeout(INIT_TIMEOUT_MS) {
                suspendCancellableCoroutine { continuation ->
                    synchronized(lock) { initToken = token }
                    val instance = try {
                        TextToSpeech(context) { status ->
                            onInitialized(token, status, continuation)
                        }
                    } catch (failure: Exception) {
                        synchronized(lock) {
                            if (initToken === token) initToken = null
                        }
                        continuation.resume(
                            TtsInitResult.Error(
                                "Не удалось создать системный TTS: " +
                                    (failure.message ?: failure.javaClass.simpleName),
                            ),
                        )
                        null
                    }
                    if (instance != null) {
                        instance.setOnUtteranceProgressListener(utteranceListener)
                        synchronized(lock) { tts = instance }
                    }
                }
            }
        } catch (timeout: TimeoutCancellationException) {
            // Token-guarded teardown: this attempt only clears state it
            // still owns, so it can never shut down an instance that
            // belongs to anyone else (e.g. one taken over by release()).
            val (aborted, result) = synchronized(lock) {
                if (initToken !== token) {
                    // The token was consumed elsewhere: either onInit won
                    // the race against the timeout (engine ready) or
                    // release() took over (already cleaned up). In neither
                    // case is the state ours to tear down.
                    null to if (initialized) {
                        TtsInitResult.Ready
                    } else {
                        TtsInitResult.Unavailable(TIMEOUT_MESSAGE)
                    }
                } else {
                    initToken = null
                    initialized = false
                    val current = tts
                    tts = null
                    current to TtsInitResult.Unavailable(TIMEOUT_MESSAGE)
                }
            }
            aborted?.shutdown()
            result
        }
    }

    /**
     * The default engine's platform voices that require no network, mapped to
     * [TtsVoice]s tagged with the default engine's readable name.
     *
     * Empty before a successful [initialize] and after [release].
     */
    override fun voices(): List<TtsVoice> {
        val (engine, engineName) = synchronized(lock) {
            if (released || !initialized) {
                null
            } else {
                tts?.let { it to engineNameFor(it) }
            }
        } ?: return emptyList()

        val platformVoices = engine.voices ?: return emptyList()
        return platformVoices
            .filterNot { it.isNetworkConnectionRequired }
            .map { voice ->
                TtsVoice(
                    engineId = engineName,
                    name = voice.name,
                    locale = voice.locale,
                    quality = voice.quality,
                    requiresNetwork = voice.isNetworkConnectionRequired,
                )
            }
    }

    /**
     * Resolves [TtsRequest.voice] to the exact platform voice (by name and
     * locale), applies rate and pitch, and speaks with `QUEUE_FLUSH`,
     * suspending until the listener reports this utterance.
     *
     * A missing voice is not approximated with `setLanguage`: speaking in the
     * wrong language (or with a network voice) would silently violate the
     * offline Armenian guarantee, so it resumes with [TtsResult.Unavailable]
     * without queueing anything. A failed `setVoice` resumes with
     * [TtsResult.Error].
     *
     * The `speak()` return code is not trusted as the result: `SUCCESS` can
     * still be followed by `onError`. A non-`SUCCESS` code means no utterance
     * was queued and therefore no callback will ever come, so it resumes with
     * [TtsResult.Error] immediately instead of waiting forever.
     */
    override suspend fun speak(request: TtsRequest): TtsResult {
        return suspendCancellableCoroutine { continuation ->
            synchronized(lock) {
                val engine = if (released || !initialized) null else tts
                if (engine == null) {
                    continuation.resume(TtsResult.Unavailable)
                    return@synchronized
                }

                val wanted = request.voice
                val platformVoice = wanted?.let { voice ->
                    engine.voices?.firstOrNull {
                        it.name == voice.name && it.locale == voice.locale
                    }
                }
                if (wanted == null || platformVoice == null) {
                    continuation.resume(TtsResult.Unavailable)
                    return@synchronized
                }

                // QUEUE_FLUSH replaces a previous request; resume it now so
                // its caller does not wait for an utterance that will never
                // complete. Ownership is taken under the lock, so this can
                // never double-resume against a racing callback.
                pending?.resume(TtsResult.Unavailable)
                pending = continuation
                pendingUtteranceId = request.utteranceId
                continuation.invokeOnCancellation {
                    synchronized(lock) {
                        if (pending === continuation) {
                            pending = null
                            pendingUtteranceId = null
                        }
                    }
                }
                if (!continuation.isActive) return@synchronized

                if (engine.setVoice(platformVoice) != TextToSpeech.SUCCESS) {
                    if (pending === continuation) {
                        pending = null
                        pendingUtteranceId = null
                        continuation.resume(TtsResult.Error(VOICE_FAILED_MESSAGE))
                    }
                    return@synchronized
                }
                engine.setSpeechRate(request.rate)
                engine.setPitch(request.pitch)

                val status = engine.speak(
                    request.text,
                    TextToSpeech.QUEUE_FLUSH,
                    null,
                    request.utteranceId,
                )
                if (status != TextToSpeech.SUCCESS && pending === continuation) {
                    pending = null
                    pendingUtteranceId = null
                    continuation.resume(TtsResult.Error(QUEUE_FAILED_MESSAGE))
                }
            }
        }
    }

    /** Stops the platform engine and resumes any active [speak] as [TtsResult.Unavailable]. */
    override fun stop() {
        val active = synchronized(lock) {
            tts?.stop()
            val continuation = pending
            pending = null
            pendingUtteranceId = null
            continuation
        }
        active?.resume(TtsResult.Unavailable)
    }

    /**
     * Marks the engine released, stops speech, resumes any active [speak] as
     * [TtsResult.Unavailable], then shuts the platform engine down.
     *
     * Idempotent: later callbacks find `released` set and are ignored, and a
     * second call finds no instance to shut down.
     */
    override fun release() {
        val (engine, active) = synchronized(lock) {
            released = true
            initToken = null
            initialized = false
            val instance = tts
            tts = null
            val continuation = pending
            pending = null
            pendingUtteranceId = null
            instance to continuation
        }
        engine?.stop()
        active?.resume(TtsResult.Unavailable)
        engine?.shutdown()
    }

    /**
     * Resumes the in-flight [speak] for [utteranceId] with [result], at most
     * once: the continuation is taken under [lock], so late callbacks, other
     * utterance ids, and callbacks after [stop] or [release] are ignored.
     */
    private fun completeUtterance(utteranceId: String?, result: TtsResult) {
        if (utteranceId == null) return
        val active = synchronized(lock) {
            if (released || pendingUtteranceId != utteranceId) {
                null
            } else {
                val continuation = pending
                pending = null
                pendingUtteranceId = null
                continuation
            }
        }
        active?.resume(result)
    }

    /**
     * Applies an `onInit` result: marks the engine ready, or tears a failed
     * instance down, then resumes [continuation] exactly once.
     *
     * A callback whose token no longer matches (timed-out or superseded
     * attempt) or that arrives after [release] is ignored; its continuation
     * was already cancelled or resumed elsewhere.
     */
    private fun onInitialized(
        token: Any,
        status: Int,
        continuation: CancellableContinuation<TtsInitResult>,
    ) {
        val (accepted, failed) = synchronized(lock) {
            if (initToken !== token || released) {
                false to null
            } else {
                initToken = null
                if (status == TextToSpeech.SUCCESS) {
                    initialized = true
                    true to null
                } else {
                    initialized = false
                    val instance = tts
                    tts = null
                    true to instance
                }
            }
        }
        if (!accepted) return
        failed?.shutdown()
        continuation.resume(
            if (status == TextToSpeech.SUCCESS) {
                TtsInitResult.Ready
            } else {
                TtsInitResult.Unavailable(
                    "Не удалось инициализировать системный TTS (код $status)",
                )
            },
        )
    }

    /**
     * Readable name of the engine owning the voices of [tts].
     *
     * A platform voice carries no engine package, so the default engine
     * package (`defaultEngine`) is resolved to its `engines` entry and the
     * entry's label is used, falling back to the package name. In v1.1
     * `tts.voices` only lists the default engine's voices, so one name fits
     * every voice returned by [voices].
     */
    private fun engineNameFor(engine: TextToSpeech): String {
        val defaultPackage = engine.defaultEngine
        val info = engine.engines?.firstOrNull { it.name == defaultPackage }
        return info?.label?.takeIf { it.isNotBlank() }
            ?: info?.name
            ?: defaultPackage
            ?: id
    }

    private companion object {
        /** Cap on waiting for the platform `onInit` callback. */
        const val INIT_TIMEOUT_MS = 10_000L

        const val TIMEOUT_MESSAGE = "Таймаут инициализации TTS"
        const val RELEASED_MESSAGE = "Движок TTS уже выпущен"
        const val SYNTH_FAILED_MESSAGE = "Ошибка синтеза речи"
        const val QUEUE_FAILED_MESSAGE = "Не удалось начать озвучивание"
        const val VOICE_FAILED_MESSAGE = "Не удалось выбрать голос"
    }
}
