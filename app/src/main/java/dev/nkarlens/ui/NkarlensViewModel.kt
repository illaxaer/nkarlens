package dev.nkarlens.ui

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.SystemClock
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.viewModelScope
import dev.nkarlens.BuildConfig
import dev.nkarlens.R
import dev.nkarlens.common.AppLog
import dev.nkarlens.common.OcrDebugConfig
import dev.nkarlens.common.OcrProfileDump
import org.json.JSONObject
import dev.nkarlens.common.BlockLogFormatter
import dev.nkarlens.domain.AlignmentResume
import dev.nkarlens.domain.AlignmentResumeAction
import dev.nkarlens.domain.AlignmentState
import dev.nkarlens.domain.BlockChange
import dev.nkarlens.domain.BlockInput
import dev.nkarlens.domain.BlockStrategy
import dev.nkarlens.domain.BlockTextFilter
import dev.nkarlens.domain.ArmenianTextFilter
import dev.nkarlens.domain.NestedBlockFilter
import dev.nkarlens.domain.PerspectiveAlignment
import dev.nkarlens.domain.EditEvent
import dev.nkarlens.domain.EditPlan
import dev.nkarlens.domain.FrameEditSession
import dev.nkarlens.domain.FrameEditState
import dev.nkarlens.domain.Language
import dev.nkarlens.domain.LensOverlayItem
import dev.nkarlens.domain.LensStage
import dev.nkarlens.domain.LensState
import dev.nkarlens.domain.PlannedBlock
import dev.nkarlens.domain.StatusText
import dev.nkarlens.domain.TranslatedBlock
import dev.nkarlens.domain.UiState
import dev.nkarlens.image.BitmapLoader
import dev.nkarlens.image.BitmapRotator
import dev.nkarlens.image.RefCountedLease
import dev.nkarlens.lens.LensCarryMatcher
import dev.nkarlens.lens.LensStateBuilder
import dev.nkarlens.lens.LensTapController
import dev.nkarlens.lens.TapOutcome
import dev.nkarlens.lens.shouldTranslateLens
import dev.nkarlens.ocr.BoundingBox
import dev.nkarlens.ocr.DetectedLayout
import dev.nkarlens.ocr.TextComponent
import dev.nkarlens.ocr.OcrLine
import dev.nkarlens.ocr.OcrProgress
import dev.nkarlens.ocr.OcrResult
import dev.nkarlens.ocr.OcrConfig
import dev.nkarlens.ocr.OcrEngine
import dev.nkarlens.ocr.paddle.PaddleOcrEngine
import dev.nkarlens.ocr.rotation.TextOrientation
import dev.nkarlens.perspective.AutoAlignDecision
import dev.nkarlens.perspective.AutoAlignPolicy
import dev.nkarlens.perspective.AutoAlignReason
import dev.nkarlens.perspective.AutoQuadDetector
import dev.nkarlens.perspective.LayoutTransform
import dev.nkarlens.perspective.QuadMath
import dev.nkarlens.perspective.PerspectiveWarper
import dev.nkarlens.perspective.Pt
import dev.nkarlens.spell.AssetWordOracle
import dev.nkarlens.spell.NormalizerPreferences
import dev.nkarlens.spell.SafeNormalizer
import dev.nkarlens.text.ProperNounDetector
import dev.nkarlens.text.ReceiptParser
import dev.nkarlens.text.SentenceSplitter
import dev.nkarlens.text.TextNormalizer
import dev.nkarlens.translate.BlockTranslator
import dev.nkarlens.translate.ModelLocator
import dev.nkarlens.translate.ModelPackInstaller
import dev.nkarlens.translate.NativeTranslatorFactory
import dev.nkarlens.translate.Translator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import kotlin.jvm.Volatile
import java.util.concurrent.atomic.AtomicReference
import org.json.JSONArray

/** One-shot events from the Lens tap path that the activity renders as UI. */
sealed interface LensEvent {
    /** Tap needed translation but the target model/translator is unavailable. */
    data object ModelMissing : LensEvent
}

class NkarlensViewModel(application: Application) : AndroidViewModel(application) {

    private companion object {
        const val PHOTO_DET_LONG_SIDE = 2000
        const val LIVE_DET_LONG_SIDE = 960
        const val ROTATION_GATE_ENABLED = true
    }

    private val app: Application get() = getApplication()

    private val _state = MutableLiveData(
        UiState(status = StatusText(R.string.status_ready)),
    )
    val state: LiveData<UiState> = _state

    private val lensStateWriter = LensStateWriter()
    val lensState: StateFlow<LensState> = lensStateWriter.state
    private val _lensEvents = MutableSharedFlow<LensEvent>(extraBufferCapacity = 1)
    val lensEvents: SharedFlow<LensEvent> = _lensEvents.asSharedFlow()
    private val properNounDetector = ProperNounDetector()

    private val normalizerPrefs by lazy { NormalizerPreferences(settingsPrefs()) }
    @Volatile private var wordOracle: AssetWordOracle? = null

    private val _normalizerStatus = MutableStateFlow(StatusText(R.string.settings_normalizer_loading))
    val normalizerStatus: StateFlow<StatusText> = _normalizerStatus.asStateFlow()
    private val _translatorStatus = MutableStateFlow(StatusText(R.string.settings_translator_loading))
    val translatorStatus: StateFlow<StatusText> = _translatorStatus.asStateFlow()

    /** Current backend name for the settings diagnostics section. */
    fun currentTranslatorName(): String? = translator?.name

    @Volatile private var ocrEngine: OcrEngine? = null
    @Volatile private var translator: Translator? = null
    @Volatile private var translatorChecked = false
    // engineMutex is non-reentrant: never acquire it while already holding it.
    private val engineMutex = Mutex()
    private val jobs = JobCoordinator(viewModelScope)
    private val cleanupScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @Volatile private var availableTargets: Set<String> = emptySet()
    private var baseBitmap: RefCountedLease<Bitmap>? = null
    private var alignedBitmap: RefCountedLease<Bitmap>? = null
    private var baseRotationAngle = 0
    private var baseDetBoxes: List<BoundingBox> = emptyList()
    private var baseComponents: List<TextComponent> = emptyList()
    private var appliedQuad: List<Pt>? = null
    private var suggestedQuad: List<Pt>? = null
    private var alignmentRevision = 0L
    private var alignmentSuggestionJob: Job? = null
    private var alignmentApplyJob: Job? = null
    private var applyPreviousStatus: StatusText? = null
@Volatile
    private var ocrResult: OcrResult? = null
    @Volatile
    private var currentReceiptContext = false
    // DF3: captureInFlight dedupes the shutter tap. The lens job coordinator
    // already cancels any running live-OCR job when a new one starts, and
    // processLensFrame has its own jobs.isLensActive guard for live frames,
    // so the old `if (jobs.isLensActive)` pre-guard in processCapturedFrame
    // silently dropped most shutter taps. captureInFlight is the only
    // dedupe we need.
    @Volatile private var captureInFlight = false
    /** Detection long side for live Lens frames; debug-overridable for A/B runs. */
    @Volatile var liveDetLongSide: Int = LIVE_DET_LONG_SIDE
    private val captureJob = AtomicReference<Job?>(null)
    private var lastTranslateMs = 0L
    private val parser = ReceiptParser()
    private val blockInputs = mutableListOf<BlockInput>()
    @Volatile
    private var blockTranslator: BlockTranslator? = liveBlockTranslator(null)

    // v1.4 frame editing: the edit session state machine (pure domain), and the
    // current blocks' line membership. Membership is written in analyze() (id →
    // block.lines for every DF4-passed block), rewritten on every committed edit
    // («Готово»), and cleared when a new analyze() starts. It is the source the
    // next edit session starts from — the stale `ocrResult` is never used for it.
    private val _editState = MutableStateFlow(FrameEditState())
    val editState: StateFlow<FrameEditState> = _editState.asStateFlow()
    private var nextEditSessionId = 0L
    private val blockMembership = mutableMapOf<Int, List<OcrLine>>()

    // Final review C2: forced (re-recognized) line sets per block id, kept
    // across edit sessions; cleared on new analysis.
    private val blockForced = mutableMapOf<Int, List<OcrLine>>()

    // User selector geometry survives «Готово»/re-entry; without it the next
    // session rebuilds the frame from the recognized-line union and silently
    // shrinks a resized frame. dirty marks frames moved/resized but not yet
    // re-recognized (dashed outline).
    private val blockFrameRects = mutableMapOf<Int, BoundingBox>()
    private val blockDirty = mutableSetOf<Int>()

    // Fix B: preload the NLLB translator in the background at VM init so the
    // first tap translation is not delayed by a cold engine load. ensureTranslator
    // has its own engineMutex + translatorChecked guard, so this is safe to run
    // concurrently with later analyze/tap calls. Failure (e.g. no pack installed)
    // is silent (logged only) — it must not surface as a user-visible error.
    init {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                wordOracle = AssetWordOracle.fromAssets(app)
                _normalizerStatus.value = StatusText(R.string.settings_normalizer_ready)
            } catch (e: Exception) {
                _normalizerStatus.value = StatusText(R.string.settings_normalizer_failed)
                AppLog.i("SPELL", "normalizer assets failed: ${e.message}")
            }
        }
        viewModelScope.launch {
            update {
                copy(
                    modelsLoading = true,
                    status = StatusText(R.string.status_models_loading),
                )
            }
            try {
                ensureTranslator()
            } catch (e: Exception) {
                AppLog.i("TRANSLATE", "preload failed: ${e.message}")
            }
            val target = _state.value?.language ?: Language.RU
            update {
                copy(
                    modelsLoading = false,
                    translationAvailable = isTranslationAvailable(target),
                    status = if (status?.resId == R.string.status_models_loading) null else status,
                )
            }
        }
    }

    private data class OrientedInput(
        val bitmap: Bitmap,
        val boxes: List<BoundingBox>,
        val components: List<TextComponent>,
        val rotationDegrees: Int,
    )

    private suspend fun orientInput(
        source: Bitmap,
        layout: DetectedLayout,
        engine: OcrEngine,
        stage: String,
    ): OrientedInput {
        val start = SystemClock.elapsedRealtime()
        var probeMs = 0L
        val decision = withContext(Dispatchers.Default) {
            TextOrientation.decide(layout.boxes, layout.components, source.width, source.height) { box, rotation ->
                val t0 = SystemClock.elapsedRealtime()
                val confidence = engine.probeConfidence(source, box, rotation)
                probeMs += SystemClock.elapsedRealtime() - t0
                confidence
            }
        }
        val orientMs = SystemClock.elapsedRealtime() - start
        AppLog.i(
            "OcrPerf",
            "orient=$stage angle=${decision.rotationDegrees} probes=${decision.probeCount} " +
                "score=${decision.score} runnerUp=${decision.runnerUpScore} " +
                "boxes=${decision.probeBoxes} selected=${decision.selectedComponents} " +
                "probeMs=$probeMs ms=$orientMs",
        )
        if (decision.rotationDegrees == 0) {
            return OrientedInput(source, layout.boxes, layout.components, 0)
        }
        val angle = decision.rotationDegrees
        val rotated = BitmapRotator.rotate(source, angle)
        val transformed = try {
            LayoutTransform.rotate(layout.boxes, layout.components, source.width, source.height, angle)
        } catch (e: Throwable) {
            if (!rotated.isRecycled && rotated !== source) rotated.recycle()
            throw e
        }
        return OrientedInput(rotated, transformed.boxes, transformed.components, angle)
    }

    fun analyze(uri: Uri) {
        synchronized(blockInputs) { blockInputs.clear() }
        blockMembership.clear()
        blockForced.clear()
        blockFrameRects.clear()
        blockDirty.clear()
        ocrResult = null
        currentReceiptContext = false
        alignmentSuggestionJob?.cancel()
        alignmentSuggestionJob = null
        alignmentApplyJob?.cancel()
        alignmentApplyJob = null
        applyPreviousStatus = null
        appliedQuad = null
        suggestedQuad = null
        update { copy(alignment = AlignmentState(), alignmentReady = false) }
        jobs.launchAnalysis {
            update {
                copy(
                    busy = true,
                    status = StatusText(R.string.status_loading),
                    error = null,
                    ocrMs = 0,
                    translateMs = 0,
                )
            }
            try {
                val debug = BuildConfig.DEBUG
                val preOcrStart = if (debug) SystemClock.elapsedRealtime() else 0L
                val loaded = withContext(Dispatchers.IO) {
                    BitmapLoader(app.contentResolver).load(uri)
                }
                val loadMs = if (debug) SystemClock.elapsedRealtime() - preOcrStart else 0L

                // DF1: publish the thumbnail immediately so the user sees
                // "the photo opened" while the rotation gate runs in the
                // background. Status is set to "распознаю…" for the same
                // reason — the spinner text tracks what is actually happening.
                // Fix C: also clear blocks so a newly picked photo does not
                // briefly display the previous photo's translated blocks.
                update {
                    copy(
                        image = loaded,
                        status = StatusText(R.string.status_ocr),
                        blocks = emptyList(),
                        translatingIds = emptySet(),
                    )
                }

                // Text orientation: one detection pass, then cheap rec probes on
                // the representative boxes of the dominant text cluster.
                var bitmapForDisplay = loaded
                var rotationAngle = 0
                var gateDetBoxes: List<BoundingBox>? = null
                var gateComponents: List<TextComponent> = emptyList()
                var gateEngine: OcrEngine? = null
                var gateDetMs = 0L
                var gateOrientMs = 0L
                var gradientMs = 0L
                var quadDetectMs = 0L
                var policyMs = 0L
                var rectifyMs = 0L
                var rectDetMs = 0L
                var rectOrientMs = 0L
                var autoReason = ""
                try {
                    if (ROTATION_GATE_ENABLED) {
                        val engineForGate = ensureOcrEngine()
                        if (engineForGate != null) {
                            gateEngine = engineForGate
                            val config = OcrConfig(detLongSide = OcrDebugConfig.photoDetLongSide)
                            val gateStart = SystemClock.elapsedRealtime()
                            val initialLayout = withContext(Dispatchers.Default) {
                                engineForGate.detectLayout(loaded, config)
                            }
                            val detMs = SystemClock.elapsedRealtime() - gateStart
                            gateDetMs = detMs
                            val orientStart = if (debug) SystemClock.elapsedRealtime() else 0L
                            val oriented = orientInput(loaded, initialLayout, engineForGate, "original")
                            val orientMs = if (debug) SystemClock.elapsedRealtime() - orientStart else 0L
                            gateOrientMs = orientMs
                            if (oriented.bitmap !== loaded) {
                                bitmapForDisplay = oriented.bitmap
                                rotationAngle = oriented.rotationDegrees
                                gateDetBoxes = oriented.boxes
                                gateComponents = oriented.components
                                // DF1: publish the rotated bitmap BEFORE recycling
                                // the unrotated `loaded` — UI may still hold a ref
                                // to `loaded` from the earlier thumbnail emit, and
                                // recycling first would flash a blank image.
                                update { copy(image = oriented.bitmap, status = StatusText(R.string.status_ocr)) }
                                if (!loaded.isRecycled) loaded.recycle()
                            } else {
                                gateDetBoxes = oriented.boxes
                                gateComponents = oriented.components
                            }
                            val gateLog = "gate=yes angle=$rotationAngle detMs=$detMs " +
                                "gateMs=${SystemClock.elapsedRealtime() - gateStart}" +
                                if (debug) " orientMs=$orientMs" else ""
                            AppLog.i("OcrPerf", gateLog)
                        }
                    } else {
                        AppLog.i("OcrPerf", "gate=no (disabled)")
                    }
                } catch (e: Throwable) {
                    if (bitmapForDisplay !== loaded && !bitmapForDisplay.isRecycled) bitmapForDisplay.recycle()
                    if (!loaded.isRecycled) loaded.recycle()
                    throw e
                }

                val gateRotation = rotationAngle
                val gateWidth = bitmapForDisplay.width
                val gateHeight = bitmapForDisplay.height
                // Auto-align detection runs before OCR/translation. A confident
                // quad is applied before OCR; otherwise the suggestion is cached
                // for the Align editor while original OCR/translation proceeds.
                var detectedQuad: List<Pt>? = null
                var autoDecision = AutoAlignDecision(false, AutoAlignReason.NO_QUAD)
                try {
                    if (gateComponents.isNotEmpty()) {
                        val autoStart = if (debug) SystemClock.elapsedRealtime() else 0L
                        val auto = withContext(Dispatchers.Default) {
                            if (debug) {
                                val gradStart = SystemClock.elapsedRealtime()
                                val grad = PerspectiveWarper.buildGradientMap(bitmapForDisplay)
                                val detectStart = SystemClock.elapsedRealtime()
                                gradientMs = detectStart - gradStart
                                val found = AutoQuadDetector.detect(
                                    gateComponents, bitmapForDisplay.width, bitmapForDisplay.height, grad,
                                )
                                quadDetectMs = SystemClock.elapsedRealtime() - detectStart
                                found
                            } else {
                                val grad = PerspectiveWarper.buildGradientMap(bitmapForDisplay)
                                AutoQuadDetector.detect(
                                    gateComponents, bitmapForDisplay.width, bitmapForDisplay.height, grad,
                                )
                            }
                        }
                        detectedQuad = auto.quad
                        val policyStart = if (debug) SystemClock.elapsedRealtime() else 0L
                        autoDecision = AutoAlignPolicy.decide(
                            auto.quad, auto.info, bitmapForDisplay.width, bitmapForDisplay.height,
                        )
                        if (debug) {
                            policyMs = SystemClock.elapsedRealtime() - policyStart
                            autoReason = autoDecision.reason.name
                        }
                        val autoLog = "autoAlign apply=${autoDecision.apply} reason=${autoDecision.reason} " +
                            "quad=${auto.quad != null} nAll=${auto.info.nAll} " +
                            "nClusters=${auto.info.nClusters} nMerged=${auto.info.nMerged} " +
                            "nSelected=${auto.info.nSelected} snapped=${auto.info.snapped} " +
                            "orientedDeg=${auto.info.orientedDeg?.let { "%.2f".format(it) }} " +
                            "coverage=${"%.4f".format(auto.info.coverage)} nCut=${auto.info.nCut} " +
                            "snapScore=${"%.3f".format(auto.info.snapScore)} snapFailed=${auto.info.snapFailed}" +
                            if (debug) {
                                " gradientMs=$gradientMs detectMs=$quadDetectMs policyMs=$policyMs " +
                                    "autoMs=${SystemClock.elapsedRealtime() - autoStart}"
                            } else {
                                ""
                            }
                        AppLog.i("JOB", autoLog)
                    }
                } catch (e: Throwable) {
                    if (!bitmapForDisplay.isRecycled) bitmapForDisplay.recycle()
                    throw e
                }

                val previousBase = baseBitmap
                val previousAligned = alignedBitmap
                val current = RefCountedLease(bitmapForDisplay) {
                    if (!it.isRecycled) it.recycle()
                }
                baseBitmap = current
                alignedBitmap = null
                baseRotationAngle = rotationAngle
                baseDetBoxes = gateDetBoxes ?: emptyList()
                baseComponents = gateComponents
                previousBase?.retire()

                var finalBitmap = bitmapForDisplay
                var finalRotation = rotationAngle
                var finalBoxes: List<BoundingBox>? = gateDetBoxes
                try {
                    if (autoDecision.apply && detectedQuad != null && gateEngine != null) {
                        val quad = detectedQuad!!
                        var rectifiedRaw: Bitmap? = null
                        var orientedOutput: Bitmap? = null
                        var newLease: RefCountedLease<Bitmap>? = null
                        try {
                            val rectifyStart = if (debug) SystemClock.elapsedRealtime() else 0L
                            rectifiedRaw = withContext(Dispatchers.Default) {
                                PerspectiveWarper.rectify(bitmapForDisplay, quad)
                            }
                            if (debug) rectifyMs = SystemClock.elapsedRealtime() - rectifyStart
                            val rectDetStart = if (debug) SystemClock.elapsedRealtime() else 0L
                            val rectLayout = withContext(Dispatchers.Default) {
                                gateEngine.detectLayout(
                                    rectifiedRaw,
                                    OcrConfig(detLongSide = OcrDebugConfig.photoDetLongSide),
                                )
                            }
                            if (debug) rectDetMs = SystemClock.elapsedRealtime() - rectDetStart
                            val rectOrientStart = if (debug) SystemClock.elapsedRealtime() else 0L
                            val orientedRect = orientInput(rectifiedRaw, rectLayout, gateEngine, "rectified")
                            if (debug) rectOrientMs = SystemClock.elapsedRealtime() - rectOrientStart
                            orientedOutput = orientedRect.bitmap
                            finalBitmap = orientedOutput
                            finalRotation = orientedRect.rotationDegrees
                            finalBoxes = orientedRect.boxes
                            if (orientedOutput !== rectifiedRaw && !rectifiedRaw.isRecycled) rectifiedRaw.recycle()
                            val lease = RefCountedLease(orientedOutput) { if (!it.isRecycled) it.recycle() }
                            newLease = lease
                            alignedBitmap = lease
                            appliedQuad = quad
                            suggestedQuad = null
                            update {
                                copy(
                                    image = orientedOutput,
                                    blocks = emptyList(),
                                    ocrLines = emptyList(),
                                    lowConfidence = false,
                                    translatingIds = emptySet(),
                                    translationAvailable = true,
                                    rotationDegrees = orientedRect.rotationDegrees,
                                    alignment = AlignmentState(
                                        active = false,
                                        applied = true,
                                        quad = quad,
                                        valid = true,
                                    ),
                                    alignmentReady = true,
                                )
                            }
                        } catch (e: Throwable) {
                            if (newLease != null) {
                                if (alignedBitmap === newLease) alignedBitmap = null
                                newLease.retire()
                            } else {
                                orientedOutput?.let { if (!it.isRecycled) it.recycle() }
                                rectifiedRaw?.let {
                                    if (!it.isRecycled && it !== orientedOutput) it.recycle()
                                }
                            }
                            throw e
                        }
                    } else {
                        suggestedQuad = detectedQuad?.takeIf {
                            QuadMath.isValidQuad(it, bitmapForDisplay.width, bitmapForDisplay.height)
                        }
                        alignedBitmap = null
                        appliedQuad = null
                        finalBitmap = bitmapForDisplay
                        finalRotation = rotationAngle
                        finalBoxes = gateDetBoxes
                        update {
                            copy(
                                image = bitmapForDisplay,
                                blocks = emptyList(),
                                ocrLines = emptyList(),
                                lowConfidence = false,
                                translatingIds = emptySet(),
                                translationAvailable = true,
                                rotationDegrees = rotationAngle,
                                alignment = AlignmentState(),
                                alignmentReady = true,
                            )
                        }
                    }
                } finally {
                    previousAligned?.retire()
                }

                if (debug) {
                    val preOcrMs = SystemClock.elapsedRealtime() - preOcrStart
                    AppLog.i(
                        "OcrPerf",
                        "photo stages loadMs=$loadMs gateDetMs=$gateDetMs gateOrientMs=$gateOrientMs " +
                            "gradientMs=$gradientMs quadDetectMs=$quadDetectMs policyMs=$policyMs " +
                            "rectifyMs=$rectifyMs rectDetMs=$rectDetMs rectOrientMs=$rectOrientMs " +
                            "preOcrMs=$preOcrMs autoApply=${autoDecision.apply} autoReason=$autoReason " +
                            "angle=$finalRotation size=${finalBitmap.width}x${finalBitmap.height}",
                    )
                    val quadJson = JSONArray()
                    detectedQuad?.forEach { pt ->
                        quadJson.put(JSONArray().put(pt.x).put(pt.y))
                    }
                    OcrProfileDump.event(
                        app,
                        "last-photo.json",
                        JSONObject()
                            .put("loadMs", loadMs)
                            .put("gateDetMs", gateDetMs)
                            .put("gateOrientMs", gateOrientMs)
                            .put("gradientMs", gradientMs)
                            .put("quadDetectMs", quadDetectMs)
                            .put("policyMs", policyMs)
                            .put("rectifyMs", rectifyMs)
                            .put("rectDetMs", rectDetMs)
                            .put("rectOrientMs", rectOrientMs)
                            .put("preOcrMs", preOcrMs)
                            .put("autoApply", autoDecision.apply)
                            .put("autoReason", autoReason)
                            .put("rotationDegrees", finalRotation)
                            .put("width", finalBitmap.width)
                            .put("height", finalBitmap.height)
                            .put("precomputedBoxes", finalBoxes?.size ?: 0)
                            .put("gateRotation", gateRotation)
                            .put("gateWidth", gateWidth)
                            .put("gateHeight", gateHeight)
                            .put("autoQuad", quadJson),
                    )
                }
                recognizeAndTranslate(finalRotation, finalBoxes)
            } catch (e: CancellationException) {
                throw e
            } catch (e: OutOfMemoryError) {
                update {
                    copy(
                        busy = false,
                        image = null,
                        alignment = AlignmentState(),
                        alignmentReady = false,
                        error = app.getString(R.string.error_image_too_large),
                    )
                }
                return@launchAnalysis
            } catch (e: Exception) {
                val target = _state.value?.language ?: Language.RU
                update {
                    copy(
                        busy = false,
                        image = null,
                        alignment = AlignmentState(),
                        alignmentReady = false,
                        status = StatusText(R.string.error_load),
                        error = e.message,
                        translationAvailable = isTranslationAvailable(target),
                    )
                }
            }
        }
    }

    private suspend fun recognizeAndTranslate(
        rotationAngle: Int,
        precomputedBoxes: List<BoundingBox>?,
    ) {
        try {
        update { copy(busy = true, status = StatusText(R.string.status_ocr), error = null) }
        val current = activeBitmapLease()
        val bitmapForOcr = current?.acquire()
        if (bitmapForOcr == null) {
            update {
                copy(
                    busy = false,
                    status = StatusText(R.string.error_load),
                    error = app.getString(R.string.error_load),
                    translatingIds = emptySet(),
                    alignment = PerspectiveAlignment.clearBusy(alignment),
                )
            }
            return
        }
                val result = try {
                    val engine = ensureOcrEngine()
                    if (engine == null) {
                        update {
                            copy(
                                busy = false,
                                status = StatusText(R.string.error_ocr_missing),
                                error = app.getString(R.string.error_ocr_missing),
                            )
                        }
                        return
                    }
                    withContext(Dispatchers.Default) {
                        val precomputed = precomputedBoxes
                        if (precomputed != null && precomputed.isNotEmpty()) {
                            // Reuse det boxes from the gate/orientation pass (no double detection).
                            // F8: guard against an empty precomputed list — fall through to fresh
                            // detection rather than calling recognize with empty boxes (which would
                            // yield no text from a hypothetical default-interface engine).
                            engine.recognize(bitmapForOcr, OcrConfig(detLongSide = OcrDebugConfig.photoDetLongSide), precomputed)
                        } else {
                            // Rotated bitmap, gate disabled, or empty precomputed: fresh detection.
                            engine.recognize(bitmapForOcr, OcrConfig(detLongSide = OcrDebugConfig.photoDetLongSide))
                        }
                    }
                } finally {
                    current.release()
                }
                ocrResult = result
                if (result.lines.isEmpty()) {
                    val noTextStatus = if (rotationAngle != 0) {
                        StatusText(
                            R.string.status_no_text,
                            parts = listOf(
                                StatusText(R.string.rotation_format, listOf(rotationAngle)),
                            ),
                        )
                    } else {
                        StatusText(R.string.status_no_text)
                    }
                    update {
                        copy(
                            busy = false,
                            status = noTextStatus,
                            ocrEngine = result.engineName,
                            ocrMs = result.elapsedMs,
                            ocrLines = result.lines,
                        )
                    }
                    // A no-text photo is the top diagnostic case ("recognized
                    // nothing"); log the OCR outcome even though translation
                    // never ran. Lens frames skip this: they repeat at frame
                    // rate and would flood the log.
                    AppLog.i(
                        "JOB",
                        "photo done ocr=${result.engineName} ocrMs=${result.elapsedMs} " +
                            "blocks=${result.blocks.size}",
                    )
                    return
                }

                // Device round 4 (2026-11-25): per-block evidence for the
                // nested-block-at-analysis decision — raw vs kept blocks.
                result.blocks.forEachIndexed { i, b ->
                    AppLog.i(
                        "OCR",
                        "raw id=$i bbox=[${b.bbox.left},${b.bbox.top},${b.bbox.right},${b.bbox.bottom}] " +
                            "conf=${b.confidence} lines=${b.lines.size} " +
                            "text=${b.text.replace("\n", "|").take(32)}",
                    )
                }
                synchronized(blockInputs) {
                    blockInputs.clear()
                    // Решение 2026-11-25: 1-символьный блок, целиком
                    // вложенный в другой текстовый блок, — мусор детекции;
                    // убираем ДО сборки blockInputs, чтобы ids/членство были
                    // консистентны (зеркалит 1-символьное правило планера).
                    val displayBlocks = NestedBlockFilter.filter(result.blocks)
                    displayBlocks.forEachIndexed { index, block ->
                        AppLog.i(
                            "OCR",
                            "keep id=$index bbox=[${block.bbox.left},${block.bbox.top},${block.bbox.right},${block.bbox.bottom}] " +
                                "conf=${block.confidence} lines=${block.lines.size} " +
                                "text=${block.text.replace("\n", "|").take(32)}",
                        )
                        val normalized = TextNormalizer.normalize(block.text)
                        // DF4: drop letter-less blocks (digits/punctuation noise
                        // like "300.00") from the display+translate pipeline. The
                        // receipt context below still sees every raw block.
                        if (!BlockTextFilter.hasLetters(normalized)) return@forEachIndexed
                        if (!ArmenianTextFilter.hasArmenian(normalized)) return@forEachIndexed
                        blockMembership[index] = block.lines
                        blockInputs += BlockInput(
                            id = index,
                            text = normalized,
                            confidence = block.confidence,
                            bbox = block.bbox,
                        )
                    }
                }
                currentReceiptContext = result.blocks.any { parser.looksLikeReceipt(it.text) }

                // Device finding 2: emit recognized blocks immediately with
                // per-block «переводится…» — frames are visible while the
                // translation runs, each card flips on its own result.
                val pending = synchronized(blockInputs) { blockInputs.toList() }
                if (pending.isEmpty()) {
                    val noTextStatus = if (rotationAngle != 0) {
                        StatusText(
                            R.string.status_no_text,
                            parts = listOf(
                                StatusText(R.string.rotation_format, listOf(rotationAngle)),
                            ),
                        )
                    } else {
                        StatusText(R.string.status_no_text)
                    }
                    update {
                        copy(
                            busy = false,
                            blocks = emptyList(),
                            status = noTextStatus,
                            lowConfidence = false,
                            ocrEngine = result.engineName,
                            ocrMs = result.elapsedMs,
                            ocrLines = result.lines,
                            translatingIds = emptySet(),
                        )
                    }
                    AppLog.i(
                        "JOB",
                        "photo done ocr=${result.engineName} ocrMs=${result.elapsedMs} " +
                            "blocks=0 (all filtered)",
                    )
                    return
                }
                update {
                    copy(
                        blocks = pending.map {
                            TranslatedBlock(
                                id = it.id,
                                originalText = it.text,
                                translation = "",
                                confidence = it.confidence,
                                bbox = it.bbox,
                                strategy = BlockStrategy.NMT_ONLY,
                                isProperNoun = properNounDetector.isProperNoun(it.text),
                            )
                        },
                        status = StatusText(R.string.status_translate),
                        lowConfidence = result.lines.any {
                            it.confidence < TranslatedBlock.LOW_CONFIDENCE
                        },
                        ocrEngine = result.engineName,
                        ocrMs = result.elapsedMs,
                        ocrLines = result.lines,
                        translatingIds = pending.map { it.id }.toSet(),
                        selectivePass = false,
                    )
                }
                AppLog.i(
                    "JOB",
                    "photo recognized ocr=${result.engineName} ocrMs=${result.elapsedMs} " +
                        "blocks=${pending.size} — translating",
                )
                if (BuildConfig.DEBUG && OcrDebugConfig.skipTranslate) {
                    update {
                        copy(
                            busy = false,
                            status = StatusText(R.string.status_ready),
                            translatingIds = emptySet(),
                        )
                    }
                    AppLog.i(
                        "JOB",
                        "photo done ocr=${result.engineName} ocrMs=${result.elapsedMs} " +
                            "translateMs=0 target=- blocks=${pending.size} skipped=1",
                    )
                    return
                }
                // The staggered loop lives in the retranslate slot, NOT in
                // this analysis job: a language switch cancels it through
                // jobs.launchRetranslate and replaces the pass wholesale
                // (Review Focus 3 semantics preserved).
                jobs.launchRetranslate {
                    val progressScope = this
                    try {
                        ensureTranslator()
                        // Read the language inside the job: setLanguage() may
                        // have changed it while OCR was running.
                        val target = _state.value?.language ?: Language.RU
                        val inputsToTranslate = synchronized(blockInputs) { blockInputs.toList() }
                        val started = System.currentTimeMillis()
                        for (input in inputsToTranslate) {
                            currentCoroutineContext().ensureActive()
                            val sentenceCount =
                                SentenceSplitter.split(TextNormalizer.normalize(input.text)).size
                                    .coerceAtLeast(1)
                            var translated: TranslatedBlock? = null
                            withContext(Dispatchers.Default) {
                                engineMutex.withLock {
                                    val active = snapshotBlockTranslator(if (isTranslationAvailable(target)) translator else null, target)
                                    translated = active.translate(
                                        id = input.id,
                                        text = input.text,
                                        confidence = input.confidence,
                                        bbox = input.bbox,
                                        target = target,
                                        receiptContext = currentReceiptContext,
                                        lineConfidences = blockMembership[input.id]?.map {
                                            BlockTranslator.LineConfidence(TextNormalizer.normalize(it.text).trim(), it.confidence)
                                        } ?: emptyList(),
                                        lines = blockMembership[input.id].orEmpty(),
                                        onProgress = { partial ->
                                            progressScope.launch(Dispatchers.Main) {
                                                update {
                                                    if (input.id !in translatingIds) {
                                                        this
                                                    } else {
                                                        copy(
                                                            blocks = blocks.map { block ->
                                                                if (block.id == input.id) {
                                                                    block.copy(translation = partial)
                                                                } else {
                                                                    block
                                                                }
                                                            },
                                                        )
                                                    }
                                                }
                                            }
                                        },
                                    )
                                }
                            }
                            currentCoroutineContext().ensureActive()
                            val done = translated!!
                            // Per-block substitution, same as an edit commit.
                            update {
                                copy(
                                    blocks = blocks.map { block ->
                                        if (block.id == done.id) done else block
                                    },
                                    translatingIds = translatingIds - done.id,
                                )
                            }
                            AppLog.i(
                                "JOB",
                                BlockLogFormatter.format(done, sentenceCount),
                            )
                        }
                        lastTranslateMs = System.currentTimeMillis() - started
                        update {
                            copy(
                                busy = false,
                                translateMs = lastTranslateMs,
                                translationAvailable = isTranslationAvailable(target),
                                translatingIds = emptySet(),
                            )
                        }
                        AppLog.i(
                            "JOB",
                            "photo done ocr=${result.engineName} ocrMs=${result.elapsedMs} " +
                                "translateMs=$lastTranslateMs target=$target blocks=${pending.size} " +
                                "translator=${translator?.name}",
                        )
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        update {
                            copy(
                                busy = false,
                                status = StatusText(R.string.error_translate, listOf(e.message ?: "")),
                                error = e.message ?: "translate",
                                translatingIds = emptySet(),
                            )
                        }
                    }
                }
        } catch (e: CancellationException) {
            throw e
        } catch (e: OutOfMemoryError) {
            update {
                copy(
                    busy = false,
                    error = app.getString(R.string.error_image_too_large),
                )
            }
        } catch (e: Exception) {
            val target = _state.value?.language ?: Language.RU
            update {
                copy(
                    busy = false,
                    status = StatusText(R.string.error_load),
                    error = e.message,
                    translationAvailable = isTranslationAvailable(target),
                )
            }
        }
    }

    private fun activeBitmapLease(): RefCountedLease<Bitmap>? = alignedBitmap ?: baseBitmap

    /** Launches the background translation pass for [ids] (resumed after a cancelled Apply). */
    private fun launchFinishTranslation(ids: Set<Int>, logLabel: String) {
        jobs.launchRetranslate {
            val progressScope = this
            try {
                translateIdsSequentially(ids, progressScope)
                AppLog.i("JOB", "$logLabel blanks=${ids.size} translateMs=$lastTranslateMs")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val target = _state.value?.language ?: Language.RU
                update {
                    copy(
                        busy = false,
                        status = StatusText(R.string.error_translate, listOf(e.message ?: "")),
                        error = e.message ?: "translate",
                        translationAvailable = isTranslationAvailable(target),
                        translatingIds = emptySet(),
                    )
                }
            }
        }
    }

    /** Restores state when an in-flight Apply job is cancelled externally (e.g. model install). */
    private fun recoverCancelledApply(restoredStatus: StatusText?) {
        val current = _state.value ?: return
        val cleared = PerspectiveAlignment.clearBusy(current.alignment)
        val plan = AlignmentResume.plan(
            blocks = current.blocks,
            ocrInProgress = restoredStatus?.resId == R.string.status_ocr,
        )
        when (plan.action) {
            AlignmentResumeAction.FINISH_TRANSLATION -> {
                AppLog.i("ALIGN", "apply cancelled externally: resume translation blanks=${plan.translationIds.size}")
                update {
                    copy(
                        busy = true,
                        error = null,
                        status = StatusText(R.string.status_translate),
                        translatingIds = plan.translationIds,
                        alignment = cleared,
                    )
                }
                launchFinishTranslation(plan.translationIds, "align apply cancel resume")
            }
            AlignmentResumeAction.RESTART_OCR -> {
                AppLog.i("ALIGN", "apply cancelled externally: restart OCR")
                update {
                    copy(
                        busy = true,
                        error = null,
                        status = StatusText(R.string.status_ocr),
                        translatingIds = emptySet(),
                        alignment = cleared,
                    )
                }
                jobs.launchAnalysis {
                    val image = activeBitmapLease()?.peek()
                    if (image == null) {
                        update {
                            copy(
                                busy = false,
                                status = StatusText(R.string.error_load),
                                error = app.getString(R.string.error_load),
                                alignment = PerspectiveAlignment.clearBusy(alignment),
                            )
                        }
                        return@launchAnalysis
                    }
                    recognizeAndTranslate(current.rotationDegrees, null)
                }
            }
            AlignmentResumeAction.NONE -> {
                AppLog.i("ALIGN", "apply cancelled externally: restore idle")
                update {
                    copy(
                        busy = false,
                        error = null,
                        status = restoredStatus,
                        translatingIds = emptySet(),
                        alignment = cleared,
                    )
                }
            }
        }
    }

    /** Bitmap shown in the alignment editor: always the unrectified oriented original. */
    fun alignmentBitmap(): Bitmap? = baseBitmap?.peek()

    fun setAlignmentMode(active: Boolean) {
        if (!active) {
            cancelAlignment()
            return
        }
        val current = _state.value ?: return
        if (current.alignment.active) return
        if (!current.alignmentReady) {
            AppLog.i("ALIGN", "open blocked: photo alignment metadata not ready")
            return
        }
        if (current.editActive || current.lensActive) return
        if (current.alignment.busy) {
            val bitmap = baseBitmap?.peek() ?: return
            AppLog.i(
                "ALIGN",
                "reopen during apply: cancel pending apply blocks=${current.blocks.size} " +
                    "translating=${current.translatingIds.size}",
            )
            val applyJob = alignmentApplyJob
            alignmentApplyJob = null
            applyJob?.cancel()
            alignmentSuggestionJob?.cancel()
            alignmentSuggestionJob = null
            alignmentRevision++
            val resumed = PerspectiveAlignment.resumePending(current.alignment, bitmap.width, bitmap.height)
            val restoredStatus = applyPreviousStatus
            applyPreviousStatus = null
            if (resumed != null) {
                val resumePlan = AlignmentResume.plan(
                    blocks = current.blocks,
                    ocrInProgress = restoredStatus?.resId == R.string.status_ocr,
                )
                when (resumePlan.action) {
                    AlignmentResumeAction.FINISH_TRANSLATION -> {
                        AppLog.i(
                            "ALIGN",
                            "apply cancel reopen action=FINISH_TRANSLATION blanks=${resumePlan.translationIds.size}",
                        )
                        update {
                            copy(
                                busy = true,
                                error = null,
                                status = StatusText(R.string.status_translate),
                                translatingIds = resumePlan.translationIds,
                                alignment = resumed,
                            )
                        }
                        launchFinishTranslation(resumePlan.translationIds, "align apply cancel resume")
                    }
                    AlignmentResumeAction.RESTART_OCR -> {
                        AppLog.i("ALIGN", "apply cancel reopen action=RESTART_OCR")
                        val rotation = current.rotationDegrees
                        update {
                            copy(
                                busy = true,
                                error = null,
                                status = StatusText(R.string.status_ocr),
                                translatingIds = emptySet(),
                                alignment = resumed,
                            )
                        }
                        jobs.launchAnalysis {
                            val image = activeBitmapLease()?.peek()
                            if (image == null) {
                                update {
                                    copy(
                                        busy = false,
                                        status = StatusText(R.string.error_load),
                                        error = app.getString(R.string.error_load),
                                        alignment = PerspectiveAlignment.clearBusy(alignment),
                                    )
                                }
                                return@launchAnalysis
                            }
                            recognizeAndTranslate(rotation, null)
                        }
                    }
                    AlignmentResumeAction.NONE -> {
                        AppLog.i("ALIGN", "apply cancel reopen action=NONE")
                        update {
                            copy(
                                busy = false,
                                error = null,
                                status = restoredStatus,
                                translatingIds = emptySet(),
                                alignment = resumed,
                            )
                        }
                    }
                }
                return
            }
            update {
                copy(
                    busy = false,
                    alignment = PerspectiveAlignment.clearBusy(_state.value?.alignment ?: AlignmentState()),
                )
            }
        }
        val latest = _state.value ?: return
        val bitmap = baseBitmap?.peek() ?: return
        alignmentSuggestionJob?.cancel()
        alignmentSuggestionJob = null
        val storedQuad = appliedQuad
        val started = PerspectiveAlignment.start(
            applied = latest.alignment.applied && storedQuad != null && storedQuad.size == 4,
            appliedQuad = storedQuad,
            imageW = bitmap.width,
            imageH = bitmap.height,
        )
        alignmentRevision++
        val rev = alignmentRevision
        if (started.applied) {
            AppLog.i("ALIGN", "open editor applied=true quad=${started.quad}")
            update { copy(alignment = started) }
            return
        }
        val cached = suggestedQuad
        if (cached != null) {
            val withSuggestion = PerspectiveAlignment.withSuggestion(
                started.copy(suggesting = true), cached, bitmap.width, bitmap.height,
            )
            update { copy(alignment = withSuggestion) }
            return
        }
        AppLog.i("ALIGN", "open editor applied=${started.applied} quad=${started.quad}")
        update { copy(alignment = started.copy(suggesting = true)) }
        // Automatic suggestion runs off the main thread from the cached det components.
        val handle = baseBitmap ?: return
        val components = baseComponents
        alignmentSuggestionJob = viewModelScope.launch {
            val result = withContext(Dispatchers.Default) {
                try {
                    val snapshot = handle.acquire() ?: return@withContext null
                    try {
                        val grad = if (components.isNotEmpty()) {
                            PerspectiveWarper.buildGradientMap(snapshot)
                        } else null
                        AutoQuadDetector.detect(components, snapshot.width, snapshot.height, grad).quad
                    } finally {
                        handle.release()
                    }
                } catch (e: Exception) {
                    null
                } catch (e: OutOfMemoryError) {
                    null
                }
            }
            val latest = _state.value ?: return@launch
            if (alignmentRevision == rev && latest.alignment.active) {
                val bmp = baseBitmap?.peek()
                if (bmp != null) {
                    val updated = PerspectiveAlignment.withSuggestion(
                        latest.alignment, result, bmp.width, bmp.height,
                    )
                    if (updated != latest.alignment) {
                        if (updated.autoSuggested) suggestedQuad = updated.quad
                        update { copy(alignment = updated) }
                    }
                }
            }
        }
    }

    fun updateAlignmentCorner(index: Int, x: Double, y: Double) {
        val current = _state.value ?: return
        val bitmap = baseBitmap?.peek() ?: return
        if (!current.alignment.active) return
        alignmentRevision++
        alignmentSuggestionJob?.cancel()
        alignmentSuggestionJob = null
        val updated = PerspectiveAlignment.moveCorner(
            current.alignment, index, x, y, bitmap.width, bitmap.height,
        )
        if (updated != current.alignment) update { copy(alignment = updated) }
    }

    fun cancelAlignment() {
        val current = _state.value ?: return
        if (current.alignment.busy) return
        alignmentSuggestionJob?.cancel()
        alignmentSuggestionJob = null
        alignmentRevision++
        update { copy(alignment = current.alignment.copy(active = false, suggesting = false, busy = false)) }
    }

    fun applyAlignment() {
        val current = _state.value ?: return
        val align = current.alignment
        if (!align.active || !align.valid || align.quad.size != 4 || align.busy) return
        alignmentSuggestionJob?.cancel()
        alignmentSuggestionJob = null
        alignmentRevision++
        suggestedQuad = null
        val handle = baseBitmap ?: return
        val quad = align.quad
        val previousStatus = current.status
        applyPreviousStatus = previousStatus
        val applyStartedAt = SystemClock.elapsedRealtime()
        AppLog.i(
            "ALIGN",
            "apply start quad=$quad blocks=${current.blocks.size} " +
                "translating=${current.translatingIds.size}",
        )
        update {
            copy(
                busy = true,
                status = StatusText(R.string.status_aligning),
                error = null,
                translatingIds = emptySet(),
                alignment = align.copy(active = false, suggesting = false, busy = true),
            )
        }
        val job = jobs.launchAnalysis {
            val self = currentCoroutineContext()[Job]
            try {
                yield()
                val source = handle.acquire()
                if (source == null) {
                    if (alignmentApplyJob === self) {
                        alignmentApplyJob = null
                        applyPreviousStatus = null
                        update {
                            copy(
                                busy = false,
                                status = StatusText(R.string.error_load),
                                error = app.getString(R.string.error_load),
                                translatingIds = emptySet(),
                                alignment = PerspectiveAlignment.clearBusy(alignment),
                            )
                        }
                    }
                    return@launchAnalysis
                }
                val applyDebug = BuildConfig.DEBUG
                val rectifyStartedAt = if (applyDebug) SystemClock.elapsedRealtime() else 0L
                val rectified = try {
                    withContext(Dispatchers.Default) {
                        PerspectiveWarper.rectify(source, quad)
                    }
                } finally {
                    handle.release()
                }
                val rectifyMs = if (applyDebug) SystemClock.elapsedRealtime() - rectifyStartedAt else 0L
                val oldAligned = alignedBitmap
                var finalBitmap = rectified
                var finalRotation = 0
                var finalBoxes: List<BoundingBox>? = null
                var committed = false
                var newLease: RefCountedLease<Bitmap>? = null
                try {
                    val engine = ensureOcrEngine()
                    if (engine != null) {
                        val detStartedAt = SystemClock.elapsedRealtime()
                        val rectLayout = withContext(Dispatchers.Default) {
                            engine.detectLayout(rectified, OcrConfig(detLongSide = OcrDebugConfig.photoDetLongSide))
                        }
                        AppLog.i(
                            "ALIGN",
                            "apply detect rectified ${rectified.width}x${rectified.height} " +
                                "detMs=${SystemClock.elapsedRealtime() - detStartedAt}",
                        )
                        val orientedRect = orientInput(rectified, rectLayout, engine, "rectified")
                        finalBitmap = orientedRect.bitmap
                        finalRotation = orientedRect.rotationDegrees
                        finalBoxes = orientedRect.boxes
                        if (finalBitmap !== rectified && !rectified.isRecycled) rectified.recycle()
                    }
                    val lease = RefCountedLease(finalBitmap) { if (!it.isRecycled) it.recycle() }
                    newLease = lease
                    synchronized(blockInputs) { blockInputs.clear() }
                    blockMembership.clear()
                    blockForced.clear()
                    blockFrameRects.clear()
                    blockDirty.clear()
                    alignedBitmap = lease
                    appliedQuad = quad
                    update {
                        copy(
                            image = finalBitmap,
                            blocks = emptyList(),
                            ocrLines = emptyList(),
                            lowConfidence = false,
                            rotationDegrees = finalRotation,
                            translatingIds = emptySet(),
                            translationAvailable = true,
                            alignment = AlignmentState(
                                active = false,
                                applied = true,
                                quad = quad,
                                valid = true,
                            ),
                        )
                    }
                    oldAligned?.retire()
                    committed = true
                    AppLog.i(
                        "ALIGN",
                        "apply commit ${finalBitmap.width}x${finalBitmap.height} rotation=$finalRotation " +
                            (if (applyDebug) "rectifyMs=$rectifyMs " else "") +
                            "ms=${SystemClock.elapsedRealtime() - applyStartedAt}",
                    )
                    if (alignmentApplyJob === self) {
                        alignmentApplyJob = null
                        applyPreviousStatus = null
                    }
                    recognizeAndTranslate(finalRotation, finalBoxes)
                } catch (e: Throwable) {
                    if (!committed) {
                        if (newLease != null) {
                            if (alignedBitmap === newLease) alignedBitmap = oldAligned
                            newLease.retire()
                        } else {
                            if (!finalBitmap.isRecycled) finalBitmap.recycle()
                            if (finalBitmap !== rectified && !rectified.isRecycled) rectified.recycle()
                        }
                    }
                    throw e
                }
            } catch (e: CancellationException) {
                AppLog.i("ALIGN", "apply cancelled")
                if (alignmentApplyJob === self) {
                    alignmentApplyJob = null
                    val restored = applyPreviousStatus
                    applyPreviousStatus = null
                    recoverCancelledApply(restored)
                }
                throw e
            } catch (e: OutOfMemoryError) {
                AppLog.w("ALIGN", "apply OOM after ${SystemClock.elapsedRealtime() - applyStartedAt}ms")
                if (alignmentApplyJob === self) {
                    alignmentApplyJob = null
                    applyPreviousStatus = null
                    update {
                        copy(
                            busy = false,
                            error = app.getString(R.string.error_image_too_large),
                            alignment = PerspectiveAlignment.clearBusy(
                                _state.value?.alignment ?: AlignmentState(),
                            ),
                        )
                    }
                }
            } catch (e: Exception) {
                AppLog.w("ALIGN", "apply failed after ${SystemClock.elapsedRealtime() - applyStartedAt}ms: $e")
                if (alignmentApplyJob === self) {
                    alignmentApplyJob = null
                    applyPreviousStatus = null
                    update {
                        copy(
                            busy = false,
                            status = StatusText(R.string.error_load),
                            error = e.message,
                            alignment = PerspectiveAlignment.clearBusy(
                                _state.value?.alignment ?: AlignmentState(),
                            ),
                        )
                    }
                }
            }
        }
        alignmentApplyJob = job
        val restoredForCompletion = previousStatus
        job.invokeOnCompletion { cause ->
            if (cause is CancellationException && alignmentApplyJob === job) {
                alignmentApplyJob = null
                applyPreviousStatus = null
                viewModelScope.launch { recoverCancelledApply(restoredForCompletion) }
            }
        }
    }

    fun resetAlignment() {
        val current = _state.value ?: return
        if (current.alignment.busy || !current.alignment.applied) return
        val base = baseBitmap ?: return
        val original = base.peek() ?: return
        AppLog.i("ALIGN", "reset start original=${original.width}x${original.height}")
        val oldAligned = alignedBitmap
        alignedBitmap = null
        appliedQuad = null
        synchronized(blockInputs) { blockInputs.clear() }
        blockMembership.clear()
        blockForced.clear()
        blockFrameRects.clear()
        blockDirty.clear()
        alignmentSuggestionJob?.cancel()
        alignmentSuggestionJob = null
        alignmentRevision++
        update {
            copy(
                busy = true,
                status = StatusText(R.string.status_ocr),
                error = null,
                image = original,
                blocks = emptyList(),
                ocrLines = emptyList(),
                lowConfidence = false,
                rotationDegrees = baseRotationAngle,
                translatingIds = emptySet(),
                translationAvailable = true,
                alignment = AlignmentState(active = false, applied = false),
            )
        }
        oldAligned?.retire()
        val precomputed = baseDetBoxes
        jobs.launchAnalysis {
            recognizeAndTranslate(baseRotationAngle, precomputed)
        }
    }

    fun setLanguage(language: Language) {
        if (_state.value?.language == language) return
        update {
            copy(
                language = language,
                translationAvailable = isTranslationAvailable(language),
                // Transliteration is English-only; a language switch must not
                // leave a Russian card in transliterated form.
                transliteratedIds = emptySet(),
            )
        }
        // A target switch invalidates every Lens translation: never re-attach an
        // old-language plaque after the user leaves and re-enters Lens.
        translationCarry.clear()
        // Even while analysis is running, restart translation now: the inline
        // retranslate inside analyze() reads the target only after OCR, and a
        // later pass would otherwise leave the UI on the old language.
        if (synchronized(blockInputs) { blockInputs.isNotEmpty() }) retranslate()
        if (_state.value?.lensActive == true && !captureInFlight) {
            LensLanguageRefresh.relaunchInNewLanguage(jobs, lensStateWriter) { translateLensBlock(it) }
        }
    }

    /**
     * Re-runs translation for the current photo (status-row «Повторить»). No-op
     * when there is nothing to translate, e.g. after a failed load with no blocks.
     */
    fun retryTranslation() {
        if (synchronized(blockInputs) { blockInputs.isNotEmpty() }) retranslate()
    }

    /**
     * Re-runs translation for one failed card («Повторить»). No-op while any
     * other translation or accurate pass is active, or when its OCR input is gone.
     */
    fun retryBlock(id: Int) {
        val state = _state.value ?: return
        // A full pass clears translatingIds but keeps busy=true; accurate passes
        // do not set busy. Both would be cancelled by launchRetranslate below.
        if (state.busy || state.translatingIds.isNotEmpty() || state.accurateBlockId != null) {
            return
        }
        synchronized(blockInputs) {
            if (blockInputs.none { it.id == id }) return
        }
        update {
            copy(
                busy = true,
                status = StatusText(R.string.status_translate),
                translatingIds = translatingIds + id,
                // Selective pass: one card, not «done of total» counts.
                selectivePass = true,
                error = null,
            )
        }
        jobs.launchRetranslate {
            try {
                translateIdsSequentially(setOf(id), this)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                update {
                    copy(
                        busy = false,
                        status = StatusText(R.string.error_translate, listOf(e.message ?: "")),
                        error = e.message ?: "translate",
                        translatingIds = translatingIds - id,
                    )
                }
            }
        }
    }

    fun toggleExpanded(id: Int) {
        update {
            copy(blocks = blocks.map { block ->
                if (block.id == id) block.copy(isExpanded = !block.isExpanded) else block
            })
        }
    }

    fun selectBlock(id: Int?) {
        update {
            copy(blocks = blocks.map { block ->
                block.copy(isSelected = block.id == id)
            })
        }
    }

    // ---------------------------------------------------------------------
    // v1.4 frame editing. The session state machine is pure (domain/); the
    // ViewModel is the glue: membership snapshot, gesture events, commit.
    // ---------------------------------------------------------------------

    fun setEditMode(active: Boolean) {
        if (!active) {
            // Plain flag flip without commit; the UI exit path is exitEdit(false).
            resetEditSession()
            update { copy(editActive = false) }
            return
        }
        val current = _state.value ?: return
        if (!current.alignmentReady || current.alignment.busy) return
        val bitmap = activeBitmapLease()?.peek() ?: return
        // Manual «Точнее» does not set busy; cancel it here too, otherwise the pass keeps
        // publishing partial translations while the user edits frames and the commit copies
        // that half-translated card as unchanged (final review 2026-11-26).
        if (AccurateInterruption.mustCancelOnEdit(current)) {
            jobs.cancelAccurate()
            // The coroutine's finally cannot run if it was cancelled before its first line;
            // release the guard here as well so «Точнее» stays usable.
            update { copy(accurateBlockId = null) }
        }
        if (current.busy) {
            // Device round 3 (2026-11-25): «Править рамки» доступна во время
            // ПЕРЕВОДА — прерывает выборочный проход; бланки добьются на
            // «Готово». Во время распознавания вход запрещён: блоки под новым
            // фото ещё не показаны.
            if (current.status?.resId != R.string.status_translate) return
            jobs.cancelRetranslate()
            update { copy(busy = false, translatingIds = emptySet()) }
        }
        val handleRadiusPx = minOf(bitmap.width, bitmap.height) * 0.03f
        _editState.value = FrameEditSession.start(
            membership = blockMembership.toMap(),
            forced = blockForced.toMap(),
            lines = current.ocrLines,
            imageWidth = bitmap.width,
            imageHeight = bitmap.height,
            handleRadiusPx = handleRadiusPx,
            sessionId = ++nextEditSessionId,
            rects = blockFrameRects.toMap(),
            dirty = blockDirty.toSet(),
        )
        update { copy(editActive = true) }
    }

    fun editTouch(event: EditEvent) {
        if (!_editState.value.active) return
        _editState.value = FrameEditSession.reduce(_editState.value, event)
    }

    fun deleteEditFrame(frameId: Int) {
        if (_editState.value.busyFrameId == frameId) return
        if (!_editState.value.active) return
        _editState.value = FrameEditSession.deleteFrame(_editState.value, frameId)
    }

    /**
     * «+ рамка» (device finding 1): a centered default frame for when
     * drawing from empty space is hard to discover. addDefaultFrame
     * guards the inactive session / empty image itself.
     */
    fun addEditFrame() {
        _editState.value = FrameEditSession.addDefaultFrame(_editState.value)
    }

    /**
     * «Распознать заново»: det+rec on the frame's crop of the source
     * bitmap. Frame coordinates already live in bitmap space (Ruling 3 —
     * the bitmap is rotated before display), so the crop origin is the
     * only offset needed. Gestures on the frame are blocked while it is
     * busy; «Отмена» cancels through jobs.cancelEdit and the finally
     * clears the flag.
     */
    fun rerecognizeFrame(frameId: Int) {
        val session = _editState.value
        if (!session.active || session.busyFrameId != null) return
        val frame = session.frames.firstOrNull { it.id == frameId } ?: return
        val handle = activeBitmapLease() ?: return
        val snapshot = handle.peek() ?: return
        val engine = ocrEngine ?: return
        // Review Focus 4: clamp the selector rect to the bitmap, min 1px.
        val left = frame.rect.left.coerceIn(0, snapshot.width - 1)
        val top = frame.rect.top.coerceIn(0, snapshot.height - 1)
        val right = frame.rect.right.coerceIn(left + 1, snapshot.width)
        val bottom = frame.rect.bottom.coerceIn(top + 1, snapshot.height)
        val sessionId = session.sessionId
        jobs.launchEdit {
            val bitmap = handle.acquire() ?: return@launchEdit
            try {
                // The job may start after the user left this session or after
                // another frame became busy. Do not set busy in that case.
                if (!FrameEditSession.isCurrentSession(_editState.value, sessionId) ||
                    _editState.value.busyFrameId != null
                ) {
                    return@launchEdit
                }
                _editState.value = FrameEditSession.setBusy(_editState.value, frameId)
                val full = left == 0 && top == 0 && right == bitmap.width && bottom == bitmap.height
                val crop = if (full) {
                    bitmap
                } else {
                    Bitmap.createBitmap(bitmap, left, top, right - left, bottom - top)
                }
                try {
                    val result = withContext(Dispatchers.Default) {
                        // Device finding 3: crops go through the same det long
                        // side as the main photo (2000, not the default 960) —
                        // big crops no longer lose words to downsampling; small
                        // crops are untouched (DetPreprocess only downscales).
                        engine.recognize(crop, OcrConfig(detLongSide = OcrDebugConfig.photoDetLongSide))
                    }
                    val offsetLines = result.lines.map { line ->
                        line.copy(
                            bbox = BoundingBox(
                                line.bbox.left + left,
                                line.bbox.top + top,
                                line.bbox.right + left,
                                line.bbox.bottom + top,
                            )
                        )
                    }
                    // Orphan guard (final review I1): if the session was left
                    // while recognize was running, the job's result belongs to
                    // a dead session — drop it instead of forcing lines into
                    // whatever session the state now holds.
                    if (FrameEditSession.isCurrentFrame(_editState.value, sessionId, frameId)) {
                        _editState.value =
                            FrameEditSession.replaceLines(_editState.value, frameId, offsetLines)
                        AppLog.i(
                            "JOB",
                            "rerecognize frame=$frameId lines=${offsetLines.size} " +
                                "crop=${right - left}x${bottom - top}"
                        )
                    } else {
                        AppLog.i("JOB", "rerecognize orphaned frame=$frameId — dropped")
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: OutOfMemoryError) {
                    AppLog.i("JOB", "rerecognize OOM frame=$frameId crop=${right - left}x${bottom - top}")
                } catch (e: Exception) {
                    // Recognition failed: un-busy and keep the session as-is;
                    // the user can retry or cancel. Matches the applyEditPlan
                    // error posture (no crash inside a launch).
                    AppLog.i("JOB", "rerecognize failed: ${e.message}")
                } finally {
                    if (!full) crop.recycle()
                }
            } catch (e: OutOfMemoryError) {
                AppLog.i("JOB", "rerecognize OOM frame=$frameId crop=${right - left}x${bottom - top}")
            } finally {
                // Orphan guard (final review I1): a cancelled job must not
                // clear the busy flag of a NEW session's recognition.
                if (FrameEditSession.isCurrentFrame(_editState.value, sessionId, frameId)) {
                    _editState.value = FrameEditSession.setBusy(_editState.value, null)
                }
                handle.release()
            }
        }
    }

    fun exitEdit(commit: Boolean) {
        val session = _editState.value
        // Final review I1: both exits cancel a running re-recognize job; its
        // completion writes are orphan-guarded in rerecognizeFrame, so a
        // new session is never touched by a job from the old one.
        jobs.cancelEdit()
        if (commit && session.active) {
            if (session.busyFrameId != null) return // recognition in flight
            val plan = FrameEditSession.plan(session, blockMembership.toMap())
            val changed = plan.blocks.filter { it.change != BlockChange.UNCHANGED }
            val hasBlanks = (_state.value?.blocks ?: emptyList())
                .any { it.translation.isBlank() }
            // Empty diff AND nothing unfinished: exit without translation.
            // Device round 3 (2026-11-25): interrupted blanks (нетронутые
            // блоки с пустым переводом) добиваются через applyEditPlan, даже
            // когда сами рамки не менялись.
            if (changed.isEmpty() && plan.removedIds.isEmpty() && !hasBlanks) {
                // Empty diff: nothing changed, nothing is retranslated.
                resetEditSession()
                update { copy(editActive = false) }
                return
            }
            applyEditPlan(plan)
            return
        }
        // Cancel: revert to the membership snapshot — in-session re-recognized
        // lines and frame moves are discarded. Device round 4 (2026-11-25):
        // blanks left by the interrupted staggered pass are finished here —
        // «Отмена» reverts frame edits but never leaves the photo hanging
        // with a stale «Перевожу…».
        resetEditSession()
        val blocksNow = _state.value?.blocks ?: emptyList()
        val blankIds = blocksNow.filter { it.translation.isBlank() }.map { it.id }.toSet()
        if (blankIds.isNotEmpty()) {
            update {
                copy(
                    editActive = false,
                    busy = true,
                    status = StatusText(R.string.status_translate),
                    translatingIds = blankIds,
                )
            }
            jobs.launchRetranslate {
                val progressScope = this
                try {
                    translateIdsSequentially(blankIds, progressScope)
                    AppLog.i(
                        "JOB",
                        "edit resume blanks=${blankIds.size} " +
                            "translateMs=$lastTranslateMs",
                    )
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    val target = _state.value?.language ?: Language.RU
                    update {
                        copy(
                            busy = false,
                            status = StatusText(R.string.error_translate, listOf(e.message ?: "")),
                            error = e.message ?: "translate",
                            translationAvailable = isTranslationAvailable(target),
                            translatingIds = emptySet(),
                        )
                    }
                }
            }
        } else if (blocksNow.isNotEmpty()) {
            // No blanks: the pass is over. The status row derives «Готово ·
            // N блоков» from the blocks themselves (MainStatus), so no
            // recomputed status is needed here.
            update {
                copy(
                    editActive = false,
                    busy = false,
                    translatingIds = emptySet(),
                )
            }
        } else {
            update { copy(editActive = false) }
        }
    }

    private fun resetEditSession() {
        _editState.value = FrameEditState()
    }

    /**
     * «Готово»: rebuild blocks from the edit plan. Untouched blocks keep their
     * exact [TranslatedBlock] instance (no isExpanded/isSelected reset, no card
     * blink); changed/new blocks are replaced empty and marked in
     * translatingIds, then retranslated one by one through the standard
     * BlockTranslator path with per-block substitution as each finishes.
     */
    private fun applyEditPlan(plan: EditPlan) {
        val current = _state.value ?: return
        val currentById = current.blocks.associateBy { it.id }
        val changedIds = mutableSetOf<Int>()
        val newBlocks = mutableListOf<TranslatedBlock>()
        synchronized(blockInputs) {
            blockInputs.clear()
            blockMembership.clear()
            blockFrameRects.clear()
            blockDirty.clear()
            plan.blocks.forEach { planned ->
                val composed = planned.lines.joinToString("\n") { it.text }
                val normalized = TextNormalizer.normalize(composed)
                // Same derivation as OcrBlock.confidence: int 0..100 average.
                val avgConfidence = if (planned.lines.isEmpty()) {
                    0
                } else {
                    planned.lines.sumOf { it.confidence } / planned.lines.size
                }
                blockMembership[planned.id] = planned.lines
                blockFrameRects[planned.id] = planned.frameRect
                if (planned.dirty) blockDirty += planned.id
                blockInputs += BlockInput(
                    id = planned.id,
                    text = normalized,
                    confidence = avgConfidence,
                    bbox = planned.bbox,
                )
                when (planned.change) {
                    BlockChange.UNCHANGED ->
                        currentById[planned.id]?.let { newBlocks += it }
                    BlockChange.CHANGED, BlockChange.NEW -> {
                        changedIds += planned.id
                        newBlocks += TranslatedBlock(
                            id = planned.id,
                            originalText = normalized,
                            translation = "",
                            confidence = avgConfidence,
                            bbox = planned.bbox,
                            strategy = BlockStrategy.NMT_ONLY,
                            isProperNoun = properNounDetector.isProperNoun(normalized),
                        )
                    }
                }
            }
        }
        // Device round 3 (2026-11-25): «Готово» добивает и прерванные бланки —
        // нетронутые блоки с пустым переводом (вход в правку прервал
        // выборочный проход). Переводятся вместе с изменёнными.
        val blankIds = newBlocks.filter { it.translation.isBlank() }.map { it.id }.toSet()
        val toTranslateIds = changedIds + blankIds
        // Final review C2: keep forced membership across sessions, keyed by
        // the planned block id (temp frame ids may be reassigned by the
        // planner — match by ordered line-set equality). The pool for the
        // next session is exactly the committed lines: the planner consumed
        // every pool line into some planned block (or dropped it letter-less),
        // so stale garbage can no longer be geometrically recaptured.
        val lineOrder = compareBy<OcrLine>({ it.bbox.top }, { it.bbox.left })
        blockForced.clear()
        for (frame in _editState.value.frames) {
            val forcedLines = frame.forcedLines ?: continue
            val match = plan.blocks.firstOrNull { it.lines == forcedLines.sortedWith(lineOrder) }
            if (match != null) blockForced[match.id] = forcedLines
        }
        val committedLines = plan.blocks.flatMap { it.lines }
        resetEditSession()
        update {
            copy(
                blocks = newBlocks,
                ocrLines = committedLines,
                translatingIds = toTranslateIds,
                editActive = false,
                busy = true,
                // Edit commit retranslates a subset: plain «Перевожу…», not counts.
                selectivePass = true,
                lowConfidence = plan.blocks.any { b ->
                    b.lines.any { it.confidence < TranslatedBlock.LOW_CONFIDENCE }
                },
                status = StatusText(R.string.status_translate),
            )
        }
        jobs.launchRetranslate {
            val progressScope = this
            try {
                translateIdsSequentially(toTranslateIds, progressScope)
                val target = _state.value?.language ?: Language.RU
                AppLog.i(
                    "JOB",
                    "edit commit changed=${changedIds.size} " +
                        "resumed=${blankIds.size - changedIds.size} " +
                        "removed=${plan.removedIds.size} " +
                        "translateMs=$lastTranslateMs target=$target",
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val target = _state.value?.language ?: Language.RU
                update {
                    copy(
                        busy = false,
                        status = StatusText(R.string.error_translate, listOf(e.message ?: "")),
                        error = e.message ?: "translate",
                        translationAvailable = isTranslationAvailable(target),
                        translatingIds = emptySet(),
                    )
                }
            }
        }
    }

    /**
     * Sequential selective-translate pass shared by «Готово» (applyEditPlan)
     * and the «Отмена»-resume path (device round 4, 2026-11-25): translates
     * exactly [toTranslateIds] through the standard BlockTranslator path,
     * substituting each block as it finishes, then lands the done status.
     */
    private suspend fun translateIdsSequentially(toTranslateIds: Set<Int>, progressScope: CoroutineScope) {
        ensureTranslator()
        val target = _state.value?.language ?: Language.RU
        val inputsToTranslate = synchronized(blockInputs) {
            blockInputs.filter { it.id in toTranslateIds }
        }
        val started = System.currentTimeMillis()
        for (input in inputsToTranslate) {
            currentCoroutineContext().ensureActive()
            val sentenceCount =
                SentenceSplitter.split(TextNormalizer.normalize(input.text)).size
                    .coerceAtLeast(1)
            var translated: TranslatedBlock? = null
            withContext(Dispatchers.Default) {
                engineMutex.withLock {
                    val active = snapshotBlockTranslator(if (isTranslationAvailable(target)) translator else null, target)
                    translated = active.translate(
                        id = input.id,
                        text = input.text,
                        confidence = input.confidence,
                        bbox = input.bbox,
                        target = target,
                        receiptContext = currentReceiptContext,
                        lineConfidences = blockMembership[input.id]?.map {
                            BlockTranslator.LineConfidence(TextNormalizer.normalize(it.text).trim(), it.confidence)
                        } ?: emptyList(),
                        lines = blockMembership[input.id].orEmpty(),
                        onProgress = { partial ->
                            progressScope.launch(Dispatchers.Main) {
                                update {
                                    if (input.id !in translatingIds) {
                                        this
                                    } else {
                                        copy(
                                            blocks = blocks.map { block ->
                                                if (block.id == input.id) {
                                                    block.copy(translation = partial)
                                                } else {
                                                    block
                                                }
                                            },
                                        )
                                    }
                                }
                            }
                        },
                    )
                }
            }
            currentCoroutineContext().ensureActive()
            val done = translated!!
            // Per-block substitution: the card flips from «переводится…»
            // to its translation the moment that block is done.
            update {
                copy(
                    blocks = blocks.map { block ->
                        if (block.id == done.id) done else block
                    },
                    translatingIds = translatingIds - done.id,
                )
            }
            AppLog.i("JOB", BlockLogFormatter.format(done, sentenceCount))
        }
        lastTranslateMs = System.currentTimeMillis() - started
        update {
            copy(
                busy = false,
                translateMs = lastTranslateMs,
                translationAvailable = isTranslationAvailable(target),
                translatingIds = emptySet(),
            )
        }
    }

    fun setLensMode(active: Boolean) {
        if (_state.value?.lensActive == active) return
        if (!active) {
            // Task 7 attaches the frame-processing job to launchLens; deactivating
            // must tear down whatever is in flight before the UI leaves Lens.
            cancelLensCapture()
            jobs.cancelLens()
        }
        update { LensMode.apply(this, active) }
        if (active) {
            // Plaques from the previous Lens session must not make the startup
            // gate think text is already on screen: that would commit the first
            // frame and wait for the 8-second throttle before OCR.
            lensStateWriter.resetForFreshLens()
            // Warm the Paddle sessions while CameraX starts so the first live
            // frame does not pay the whole model init cost.
            viewModelScope.launch(Dispatchers.Default) {
                runCatching { ensureOcrEngine() }
            }
        }
    }

    /** Clears the Lens overlay when entering a fresh freeze or leaving Lens. */
    fun clearLensOverlay() {
        lensStateWriter.clear()
    }

    /** Moves the startup stage past camera binding; no-op once blocks or another stage exist. */
    fun lensCameraReady() {
        val token = lensStateWriter.currentToken()
        lensStateWriter.update(token) { state ->
            if (state.stage == LensStage.STARTING && state.items.isEmpty()) {
                state.copy(stage = LensStage.SEARCHING)
            } else {
                state
            }
        }
    }

    /**
     * Leaves the frozen capture immediately and invalidates its OCR job.
     * The shutter uses this while the capture is still recognizing; a late
     * result must not repaint the live preview.
     */
    fun cancelLensCapture() {
        captureInFlight = false
        captureJob.getAndSet(null)?.cancel()
        lensStateWriter.clear()
    }

    // Task 8: live Lens path now does OCR only; translation runs on tap (translateLensBlock).
    // No BlockTranslator calls here. Returns false when a previous lens job is still running;
    // the frame is dropped (and recycled) so slow translation is never cancelled mid-flight.
    //
    // F3: translation carry — completed tap translations are preserved across frame rebuilds
    // by matching on normalized text content (not positional id). The carry map is pruned to
    // only include texts present in the current frame so it doesn't grow unboundedly.
    private data class CarriedTranslation(
        val translation: String,
        val correctionCount: Int = 0,
        val correctedText: String? = null,
    )

    private val translationCarry = mutableMapOf<String, CarriedTranslation>()

    /**
     * Shared pipeline: build untranslated overlay state from OCR result, apply translation carry,
     * prune stale translatingIds, prune carry map. Used by BOTH processLensFrame (live) and
     * processCapturedFrame (stop-frame). Returns LensState with busy=false.
     *
     * This is the recognition-only path — no NMT here. Translation happens on-demand via tap
     * (LensTapController) or not at all (stop-frame).
     */
    private fun buildLensOverlayState(result: OcrResult): LensState {
        // The live Lens path must use the same source gate as the Full photo
        // path: drop digit-only noise, mixed-script junk and blocks without
        // Armenian letters. Keep the original OCR index as the block id so
        // LensStateBuilder can still find the OCR lines for words/bbox.
        val untranslated = result.blocks.mapIndexedNotNull { index, ocrBlock ->
            val normalized = TextNormalizer.normalize(ocrBlock.text)
            if (!BlockTextFilter.hasLetters(normalized)) return@mapIndexedNotNull null
            if (!ArmenianTextFilter.hasArmenian(normalized)) return@mapIndexedNotNull null
            TranslatedBlock(
                id = index,
                originalText = normalized,
                translation = "",
                confidence = ocrBlock.confidence,
                bbox = ocrBlock.bbox,
                strategy = BlockStrategy.NMT_ONLY,
                isProperNoun = properNounDetector.isProperNoun(normalized),
            )
        }

        // F3: carry translations from the previous frame. Match by normalized text
        // so a translation for "Բարև" stays attached even if the frame rebuilt and
        // the block moved to a different id. A2: fuzzy fallback — OCR wobble across
        // frames produces a slightly different key; when exact misses, fall back to
        // the best similar key in the carry map. Prune carry entries not matched
        // (either exactly or fuzzily) in this frame.
        val carryKeys = mutableSetOf<String>()
        val carryKeyList = translationCarry.keys.toList() // memoize once per frame
        val carried = untranslated.map { block ->
            val key = TextNormalizer.toSingleLine(block.originalText)
            val carriedTranslation = translationCarry[key]
                ?: LensCarryMatcher.bestKey(key, carryKeyList)?.let { translationCarry[it] }
            if (carriedTranslation != null) {
                carryKeys.add(key)
                // A2 fix: migrate the translation to the CURRENT key. On a fuzzy
                // hit the translation lives under an old (soon-pruned) key; without
                // this re-key the very next frame loses it.
                translationCarry[key] = carriedTranslation
                block.copy(
                    translation = carriedTranslation.translation,
                    correctionCount = carriedTranslation.correctionCount,
                    correctedText = carriedTranslation.correctedText,
                )
            } else {
                block
            }
        }

        // F3: drop translatingIds whose text changed (the pending translation
        // will be discarded by LensTapController when it returns). A2: tolerate
        // OCR wobble — if the new text is similar to the old text, keep the id
        // in translatingIds (the pending translation is still for this content).
        val previousItems = lensStateWriter.current().items
        val previousTextById = previousItems.associate { it.id to TextNormalizer.toSingleLine(it.originalText) }
        val staleIds = mutableSetOf<Int>()
        for (block in carried) {
            val prevText = previousTextById[block.id]
            val newText = TextNormalizer.toSingleLine(block.originalText)
            if (prevText != null && prevText != newText && !LensCarryMatcher.isSimilar(prevText, newText)) {
                staleIds.add(block.id)
            }
        }
        val liveTranslatingIds = lensStateWriter.current().translatingIds - staleIds

        val built = LensStateBuilder.build(
            result,
            carried,
            translatingIds = liveTranslatingIds,
        )

        // Prune carry: keep only keys present in the current frame.
        translationCarry.keys.retainAll(carryKeys)

        // isCapture=false is a no-op for the live path and makes the shared
        // helper a safe exit for the capture path (banner gate resets here).
        return built.copy(busy = false, isCapture = false)
    }

    /**
     * Applies one OCR progress event to the lens stage through [token]. A stale
     * event from an earlier frame is rejected by the writer generation guard.
     */
    private fun onLensProgress(token: Long, progress: OcrProgress) {
        val state = lensStateWriter.current()
        val stage = nextLensStage(state.stage, progress, state.items.isNotEmpty())
        if (stage != state.stage) {
            lensStateWriter.update(token) { it.copy(stage = stage) }
        }
    }

    fun processLensFrame(
        bitmap: Bitmap,
        onProgress: ((OcrProgress) -> Unit)? = null,
        onResult: ((OcrResult) -> Unit)? = null,
        onOcrStart: (() -> Unit)? = null,
    ): Boolean {
        if (jobs.isLensActive) {
            bitmap.recycle()
            return false
        }
        val token = lensStateWriter.begin()
        val job = jobs.launchLens {
            runCatching { onOcrStart?.invoke() }
            lensStateWriter.update(token) { it.liveFrameStarted() }
            try {
                val engine = ensureOcrEngine()
                if (engine == null) {
                    lensStateWriter.update(token) {
                        it.copy(
                            busy = false,
                            error = StatusText(R.string.error_ocr_missing),
                        )
                    }
                    return@launchLens
                }
                val result = withContext(Dispatchers.Default) {
                    engine.recognize(
                        bitmap,
                        // Live detection uses the analyzer's native 960 px; capture
                        // and full-photo paths keep PHOTO_DET_LONG_SIDE.
                        OcrConfig(detLongSide = liveDetLongSide),
                    ) { progress ->
                        onLensProgress(token, progress)
                        runCatching { onProgress?.invoke(progress) }
                    }
                }
                runCatching { onResult?.invoke(result) }

                if (result.blocks.isEmpty()) {
                    // Blurred/black start-up frames yield no text; keep the previous overlay
                    // instead of blanking it. The sideways hint still updates from det boxes.
                    lensStateWriter.update(token) {
                        it.copy(
                            busy = false,
                            stage = stageAfterEmptyOcr(it.stage, it.items.isNotEmpty()),
                            rotationHint = LensStateBuilder.isSideways(
                                result.detBoxes,
                                result.imageWidth,
                                result.imageHeight,
                            ),
                        )
                    }
                    return@launchLens
                }

                // Task 8: no live NMT — recognition-only. Build overlay items from the OCR
                // result with untranslated text (translatedText falls back to originalText
                // when translation is blank). The user taps to translate on demand.
                val stateStartedAt = if (BuildConfig.DEBUG) SystemClock.elapsedRealtime() else 0L
                val built = buildLensOverlayState(result)
                if (BuildConfig.DEBUG) {
                    AppLog.i(
                        "OcrPerf",
                        "lens state kind=live ms=${SystemClock.elapsedRealtime() - stateStartedAt} " +
                            "items=${built.items.size} blocks=${result.blocks.size}",
                    )
                }
                lensStateWriter.update(token) { built }

                // Compute carry size for logging (items with non-blank translation).
                val carrySize = built.items.count { it.translatedText != it.originalText }

                AppLog.i(
                    "JOB",
                    "lens done ocr=${result.engineName} ocrMs=${result.elapsedMs} " +
                        "blocks=${result.blocks.size} carry=$carrySize (recognition only, NMT on tap)",
                )
            } catch (e: CancellationException) {
                lensStateWriter.update(token) { it.copy(busy = false) }
                throw e
            } catch (e: OutOfMemoryError) {
                lensStateWriter.update(token) {
                    it.copy(
                        busy = false,
                        error = StatusText(R.string.error_image_too_large),
                    )
                }
            } catch (e: Exception) {
                lensStateWriter.update(token) {
                    it.copy(
                        busy = false,
                        error = StatusText(R.string.lens_camera_error),
                    )
                }
            }
        }
        job.releaseOnCompletion(bitmap) { frame ->
            if (!frame.isRecycled) frame.recycle()
        }
        return true
    }

    /**
     * F4: recognition-only stop-frame capture (user ruling: no NMT here).
     * Recognizes with the Lens config (960) and emits an untranslated LensState
     * (tap translations already in the carry are re-attached). Translation stays
     * on-demand via tap-to-translate. busy=true during recognition only.
     */
    fun processCapturedFrame(bitmap: Bitmap) {
        // DF3: drop repeat shutter taps while a capture is already running.
        // The live-frame guard is gone — launchLens cancels the in-flight
        // live-OCR job, and processLensFrame has its own isLensActive guard,
        // so a live frame arriving mid-capture is discarded there instead.
        if (captureInFlight) {
            bitmap.recycle()
            return
        }
        captureInFlight = true
        val token = lensStateWriter.begin()
        // DF3: busy=true on the caller thread so the indicator appears before
        // launchLens schedules the coroutine. StateFlow.value is thread-safe.
        // isCapture=true gates the banner to real captures only.
        lensStateWriter.update(token) {
            it.copy(busy = true, isCapture = true, error = null, noText = false)
        }
        val job = jobs.launchLens(start = CoroutineStart.LAZY) {
            try {
                val engine = ensureOcrEngine()
                if (engine == null) {
                    lensStateWriter.update(token) {
                        it.copy(
                            busy = false,
                            isCapture = false,
                            error = StatusText(R.string.error_ocr_missing),
                        )
                    }
                    return@launchLens
                }
                val result = withContext(Dispatchers.Default) {
                    engine.recognize(bitmap, OcrConfig(detLongSide = OcrDebugConfig.captureDetLongSide))
                }

                val rotationHint = LensStateBuilder.isSideways(
                    result.detBoxes, result.imageWidth, result.imageHeight,
                )

                if (result.blocks.isEmpty()) {
                    lensStateWriter.update(token) { it.captureEmpty(rotationHint) }
                    AppLog.i("JOB", "capture done ocr=${result.engineName} blocks=0 (no text)")
                    return@launchLens
                }

                val stateStartedAt = if (BuildConfig.DEBUG) SystemClock.elapsedRealtime() else 0L
                val built = buildLensOverlayState(result)
                if (BuildConfig.DEBUG) {
                    AppLog.i(
                        "OcrPerf",
                        "lens state kind=capture ms=${SystemClock.elapsedRealtime() - stateStartedAt} " +
                            "items=${built.items.size} blocks=${result.blocks.size}",
                    )
                }
                if (built.items.isEmpty()) {
                    lensStateWriter.update(token) { built.captureEmpty(rotationHint) }
                    AppLog.i(
                        "JOB",
                        "capture done ocr=${result.engineName} blocks=${result.blocks.size} " +
                            "kept=0 (no translatable text)",
                    )
                    return@launchLens
                }
                lensStateWriter.update(token) { built }
                AppLog.i(
                    "JOB",
                    "capture done ocr=${result.engineName} ocrMs=${result.elapsedMs} " +
                        "blocks=${result.blocks.size} (recognition only)",
                )
            } catch (e: CancellationException) {
                lensStateWriter.update(token) { it.captureFinished() }
                throw e
            } catch (e: OutOfMemoryError) {
                lensStateWriter.update(token) {
                    it.copy(
                        busy = false,
                        isCapture = false,
                        error = StatusText(R.string.error_image_too_large),
                    )
                }
            } catch (e: Exception) {
                lensStateWriter.update(token) {
                    it.copy(
                        busy = false,
                        isCapture = false,
                        error = StatusText(R.string.lens_camera_error),
                    )
                }
            }
        }
        captureJob.set(job)
        job.releaseOnCompletion(bitmap) { frame ->
            if (!frame.isRecycled) frame.recycle()
        }
        onCaptureJobCompletion(job, token, captureJob, lensStateWriter) {
            captureInFlight = false
        }
        job.start()
    }

    /**
     * Task 8: tap-to-translate entry point. The busy indicator is flipped synchronously on
     * the caller thread (< 100 ms to visible response) before any background work starts.
     * The actual translation runs on Default dispatcher under engineMutex.
     */
    fun translateLensBlock(item: LensOverlayItem) {
        // F9.1: ignore repeat tap while this id is already translating (no duplicate job),
        // and never restart a finished plaque: re-translation here would discard the
        // ready text for 7–10 seconds. Language switches reset plaques separately.
        if (!shouldTranslateLens(item, lensStateWriter.current().translatingIds)) return
        // Lazy-init the tap controller so the testable LensTapController seam is reused.
        val controller = lensTapController
            ?: LensTapController(lensStateAccessor, engineMutex).also {
                lensTapController = it
            }
        // Synchronous busy flip (the <100 ms guarantee): StateFlow emit on the caller thread.
        val token = controller.markBusy(item)
        val target = _state.value?.language ?: Language.RU
        // Background translation: the coordinator owns the job and joins it on clear.
        jobs.launchTap {
            if (controller.translate(item, target, token) == TapOutcome.MISSING_TRANSLATOR) {
                _lensEvents.emit(LensEvent.ModelMissing)
            }
        }
    }

    private var lensTapController: LensTapController? = null

    private val lensStateAccessor = object : LensTapController.StateAccessor {
        override fun current(): LensState = lensStateWriter.current()
        override fun currentToken(): Long = lensStateWriter.currentToken()
        override fun update(
            token: Long,
            transform: (LensState) -> LensState,
        ): Boolean = lensStateWriter.update(token, transform)
        override fun getBlockTranslator(): BlockTranslator? = blockTranslator
        override fun isTranslationAvailable(target: Language): Boolean =
            this@NkarlensViewModel.isTranslationAvailable(target)
        override suspend fun ensureTranslator() {
            // Reuses the VM's own ensureTranslator — same mutex discipline the photo flow uses.
            this@NkarlensViewModel.ensureTranslator()
        }
        override fun carryTranslation(normalizedText: String, translated: TranslatedBlock) {
            if (translated.translation.isNotBlank()) {
                translationCarry[normalizedText] = CarriedTranslation(
                    translation = translated.translation,
                    correctionCount = translated.correctionCount,
                    correctedText = translated.correctedText,
                )
            }
        }
    }

    fun updateBlockText(id: Int, text: String) {
        val index = synchronized(blockInputs) { blockInputs.indexOfFirst { it.id == id } }
        if (index < 0) return
        val normalized = TextNormalizer.normalize(text)
        if (normalized.isBlank()) return
        synchronized(blockInputs) {
            val current = blockInputs.indexOfFirst { it.id == id }
            if (current >= 0) {
                blockInputs[current] = blockInputs[current].copy(text = normalized)
            }
        }
        retranslate()
    }

    /** Toggles the readable transliteration of one card without retranslating. */
    fun toggleBlockTransliteration(id: Int) {
        if (_state.value?.blocks?.any { it.id == id } != true) return
        update { withTransliterationToggled(id) }
    }

    /**
     * Removes one block from the result and from every OCR input the next
     * retranslation uses. An in-flight accurate pass for this block is
     * cancelled first so it cannot publish the deleted card back.
     */
    fun deleteBlock(id: Int) {
        val state = _state.value ?: return
        if (state.busy) return
        if (state.blocks.none { it.id == id }) return
        if (state.accurateBlockId == id) jobs.cancelAccurate()
        synchronized(blockInputs) {
            blockInputs.removeAll { it.id == id }
            blockMembership.remove(id)
            blockForced.remove(id)
            blockFrameRects.remove(id)
            blockDirty.remove(id)
        }
        update { withBlockDeleted(id) }
    }

    fun installModelPack(uri: Uri) {
        jobs.launchInstall {
            update {
                copy(
                    busy = true,
                    installingModel = true,
                    status = StatusText(R.string.status_model_installing),
                    error = null,
                )
            }
            try {
                val result = withContext(Dispatchers.IO) {
                    val input = app.contentResolver.openInputStream(uri)
                        ?: throw IllegalStateException("Не удалось открыть архив")
                    input.use {
                        AppLog.i("PACK", "install start")
                        ModelPackInstaller.install(it, ModelLocator.nmtRoot(app))
                    }
                }
                resetTranslator()
                ensureTranslator()
                val installedTarget = _state.value?.language ?: Language.RU
                val translationAvailable = isTranslationAvailable(installedTarget)
                val hasInputs = synchronized(blockInputs) { blockInputs.isNotEmpty() }
                // Спека требует «успех (какие пары)» безусловно: логируем до
                // развилки, иначе канонический поток «фото → баннер → установка»
                // (hasInputs = true, retranslate) оставлял бы лог молчаливым.
                AppLog.i("PACK", "installed: ${result.installedTargets}")
                if (hasInputs) {
                    // The pack is ready; do not leave the install action disabled
                    // while the wholesale retranslate runs.
                    update {
                        copy(
                            installingModel = false,
                            translationAvailable = translationAvailable,
                        )
                    }
                    retranslate()
                } else {
                    val installed = result.installedTargets
                        .sorted()
                        .joinToString(", ") { it.uppercase() }
                    val skipped = result.skippedTargets
                        .sorted()
                        .joinToString(", ") { it.uppercase() }
                    val status = if (skipped.isEmpty()) {
                        StatusText(R.string.status_model_installed, listOf(installed))
                    } else {
                        StatusText(
                            R.string.status_model_installed_skipped,
                            listOf(installed, skipped),
                        )
                    }
                    update {
                        copy(
                            busy = false,
                            installingModel = false,
                            status = status,
                            translationAvailable = translationAvailable,
                        )
                    }
                }
            } catch (e: CancellationException) {
                // A newer install owns the flag; app teardown makes it irrelevant.
                throw e
            } catch (e: Exception) {
                AppLog.e("PACK", "install failed", e)
                update {
                    copy(
                        busy = false,
                        installingModel = false,
                        status = StatusText(
                            R.string.error_model_install,
                            listOf(e.message ?: ""),
                        ),
                        error = e.message,
                    )
                }
            }
        }
    }

    fun buildShareText(context: Context): String {
        val current = _state.value ?: return ""
        if (current.blocks.isEmpty()) return ""
        val targetName = context.getString(
            if (current.language == Language.RU) {
                R.string.share_target_russian
            } else {
                R.string.share_target_english
            },
        )
        return buildString {
            appendLine(context.getString(R.string.share_header_format, targetName))
            current.blocks.forEach { block ->
                appendLine()
                appendLine(block.translation.ifBlank { block.originalText })
            }
        }.trim()
    }

    private fun retranslate() {
        jobs.launchRetranslate {
            update {
                copy(
                    busy = true,
                    status = StatusText(R.string.status_translate),
                    error = null,
                    // Wholesale retranslate replaces every card; a cancelled
                    // selective pass must not leave stale «переводится…» ids.
                    translatingIds = emptySet(),
                    selectivePass = false,
                )
            }
            try {
                ensureTranslator()
                val target = _state.value?.language ?: Language.RU
                val translated = withContext(Dispatchers.Default) { translateInputs(target) }
                update {
                    copy(
                        blocks = translated,
                        busy = false,
                        translateMs = lastTranslateMs,
                        translationAvailable = isTranslationAvailable(target),
                        translatingIds = emptySet(),
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val target = _state.value?.language ?: Language.RU
                update {
                    copy(
                        busy = false,
                        status = StatusText(R.string.error_translate, listOf(e.message ?: "")),
                        error = e.message ?: "translate",
                        translationAvailable = isTranslationAvailable(target),
                    )
                }
            }
        }
    }

    private suspend fun ensureOcrEngine(): OcrEngine? {
        if (jobs.isCleared) return null
        ocrEngine?.let { return it }
        return engineMutex.withLock {
            if (jobs.isCleared) return@withLock null
            ocrEngine?.let { return@withLock it }
            var created: OcrEngine? = null
            var published = false
            try {
                created = withContext(Dispatchers.IO) {
                    PaddleOcrEngine(app).also { engine ->
                        created = engine
                        engine.initialize()
                    }
                }
                if (!jobs.isCleared) {
                    ocrEngine = created
                    published = true
                }
            } finally {
                if (!published) {
                    runCatching { created?.close() }
                }
            }
            if (published) created else null
        }
    }

    private suspend fun ensureTranslator() {
        if (jobs.isCleared) return
        engineMutex.withLock {
            if (jobs.isCleared) return@withLock
            if (translatorChecked) return@withLock
            val root = ModelLocator.nmtRoot(app)
            ModelLocator.cleanupStaleArtifacts(root)
            availableTargets = ModelLocator.availableTargets(root)
            if (availableTargets.isEmpty()) {
                translator = null
                blockTranslator = liveBlockTranslator(null)
                translatorChecked = true
                _translatorStatus.value = StatusText(R.string.settings_translator_missing)
                return@withLock
            }
            var created: Translator? = null
            var published = false
            try {
                created = withContext(Dispatchers.Default) {
                    NativeTranslatorFactory.create(root).also { created = it }
                }
                if (!jobs.isCleared) {
                    blockTranslator = liveBlockTranslator(created)
                    translator = created
                    translatorChecked = true
                    published = true
                    _translatorStatus.value = StatusText(
                        R.string.settings_translator_ready,
                        listOf(availableTargets.joinToString(", ") { it.uppercase() }),
                    )
                }
            } finally {
                // Cancellation after the factory returned: the translator was never stored,
                // so close it here; also restore the check flag as the old catch path did.
                if (!published) {
                    translatorChecked = false
                    _translatorStatus.value = StatusText(R.string.settings_translator_failed)
                    runCatching { created?.close() }
                }
            }
        }
    }

    private suspend fun resetTranslator() {
        engineMutex.withLock {
            val old = translator
            translator = null
            translatorChecked = false
            availableTargets = emptySet()
            blockTranslator = liveBlockTranslator(null)
            _translatorStatus.value = StatusText(R.string.settings_translator_loading)
            if (old != null) {
                withContext(Dispatchers.Default) {
                    runCatching { old.close() }
                }
            }
        }
    }

    /**
     * Null until the assets are loaded or when the user turned the feature off.
     * Reads settings on every call so the master switch applies to the next block.
     */
    private fun safeNormalizer(): SafeNormalizer? {
        if (!normalizerPrefs.enabled) return null
        val oracle = wordOracle ?: return null
        return SafeNormalizer(
            oracle,
            oracle.excluded,
            normalizerPrefs.enabledCategories(),
            protected = oracle,
        )
    }

    /**
     * Long-lived translator used by init/ensure/reset and the lens path: its
     * providers read live debug settings on every call.
     */
    private fun liveBlockTranslator(translator: Translator?): BlockTranslator = BlockTranslator(
        translator = translator,
        beamOverrideProvider = { debugBeamOverride() },
        hybridMinWordsProvider = { hybridMinWords() },
        hybridConfidenceThresholdProvider = { hybridConfidenceThreshold() },
        hybridEnabledProvider = { this.translator?.supportsHybridBeam == true },
        normalizerProvider = { safeNormalizer() },
    )

    /** Per-block snapshot of the settings, so a mid-pass settings change cannot split one block. */
    private fun snapshotBlockTranslator(
        translator: Translator?,
        target: Language,
        forceBeam: Int = 0,
    ): BlockTranslator {
        val override = if (forceBeam > 0) forceBeam else debugBeamOverride()
        val minWords = hybridMinWords()
        val confThreshold = hybridConfidenceThreshold()
        val hybridEnabled = target == Language.RU && translator?.supportsHybridBeam == true
        val normalizer = safeNormalizer()
        return BlockTranslator(
            translator,
            beamOverrideProvider = { override },
            hybridMinWordsProvider = { minWords },
            hybridConfidenceThresholdProvider = { confThreshold },
            hybridEnabledProvider = { hybridEnabled },
            normalizerProvider = { normalizer },
        )
    }

    /** Manual «Точнее» action: re-run one fast block at [BlockTranslator.ACCURATE_BEAM]. */
    fun retranslateAccurate(id: Int) {
        val state = _state.value ?: return
        if (state.accurateBlockId != null) return
        if (state.busy || state.translatingIds.isNotEmpty()) return
        val block = state.blocks.firstOrNull { it.id == id } ?: return
        if (block.accuratePass) return
        if (block.strategy != BlockStrategy.NMT_ONLY &&
            block.strategy != BlockStrategy.PROTECT_AND_NMT
        ) {
            return
        }
        val input = synchronized(blockInputs) { blockInputs.firstOrNull { it.id == id } } ?: return
        val target = state.language
        val hybrid = target == Language.RU && translator?.supportsHybridBeam == true
        val beam = BlockTranslator.accurateBeamFor(block.beamUsed, hybrid)
        val previousTranslation = block.translation
        update {
            copy(
                accurateBlockId = id,
                translatingIds = translatingIds + id,
                // Match the first-pass behaviour: clear the old text and let the
                // partial progress callback fill it sentence by sentence.
                blocks = blocks.map {
                    if (it.id == id) it.copy(translation = "") else it
                },
            )
        }
        jobs.launchAccurate {
            val progressScope = this
            try {
                ensureTranslator()
                val sentenceCount =
                    SentenceSplitter.split(TextNormalizer.normalize(input.text)).size
                        .coerceAtLeast(1)
                val lines = blockMembership[id]?.map {
                    BlockTranslator.LineConfidence(TextNormalizer.normalize(it.text).trim(), it.confidence)
                } ?: emptyList()
                val done = withContext(Dispatchers.Default) {
                    engineMutex.withLock {
                        snapshotBlockTranslator(
                            if (isTranslationAvailable(target)) translator else null,
                            target,
                            forceBeam = beam,
                        ).translate(
                            id = input.id,
                            text = input.text,
                            confidence = input.confidence,
                            bbox = input.bbox,
                            target = target,
                            receiptContext = currentReceiptContext,
                            lineConfidences = lines,
                            lines = blockMembership[input.id].orEmpty(),
                            onProgress = { partial ->
                                progressScope.launch(Dispatchers.Main) {
                                    update {
                                        if (accurateBlockId != id) {
                                            this
                                        } else {
                                            copy(blocks = blocks.map {
                                                if (it.id == id) it.copy(translation = partial) else it
                                            })
                                        }
                                    }
                                }
                            },
                        )
                    }
                }
                currentCoroutineContext().ensureActive()
                update {
                    copy(blocks = blocks.map {
                        if (it.id == id) done.copy(accuratePass = true) else it
                    })
                }
                AppLog.i("JOB", BlockLogFormatter.format(done, sentenceCount))
            } catch (e: CancellationException) {
                update { AccurateInterruption.restore(this, id, previousTranslation) }
                throw e
            } catch (e: Exception) {
                AppLog.i("JOB", "accurate translate failed id=$id: ${e.message}")
                update { AccurateInterruption.restore(this, id, previousTranslation) }
            } finally {
                // Conditional: a stale pass must not clear the guard of a newer one.
                update {
                    copy(
                        accurateBlockId = if (accurateBlockId == id) null else accurateBlockId,
                        translatingIds = translatingIds - id,
                    )
                }
            }
        }
    }

    fun debugBeamOverride(): Int =
        app.getSharedPreferences("debug", android.content.Context.MODE_PRIVATE)
            .getInt("debug_beam_override", 0)

    fun setDebugBeamOverride(value: Int) {
        app.getSharedPreferences("debug", android.content.Context.MODE_PRIVATE)
            .edit().putInt("debug_beam_override", value).apply()
    }

    private fun settingsPrefs() =
        app.getSharedPreferences("settings", android.content.Context.MODE_PRIVATE)

    fun hybridMinWords(): Int = settingsPrefs().getInt("hybrid_min_words", 4)

    fun setHybridMinWords(value: Int) {
        settingsPrefs().edit().putInt("hybrid_min_words", value.coerceIn(1, 20)).apply()
    }

    fun hybridConfidenceThreshold(): Int =
        settingsPrefs().getInt("hybrid_conf_threshold", 85)

    fun setHybridConfidenceThreshold(value: Int) {
        settingsPrefs().edit().putInt("hybrid_conf_threshold", value.coerceIn(0, 100)).apply()
    }

    private fun isTranslationAvailable(target: Language): Boolean {
        val currentTranslator = translator ?: return false
        return target.code in availableTargets && currentTranslator.isHealthy(target.code)
    }

    private suspend fun translateInputs(target: Language): List<TranslatedBlock> {
        val inputs = synchronized(blockInputs) { blockInputs.toList() }
        val started = System.currentTimeMillis()
        return engineMutex.withLock {
            val active = snapshotBlockTranslator(if (isTranslationAvailable(target)) translator else null, target)
            val translated = inputs.map { input ->
                currentCoroutineContext().ensureActive()
                val sentenceCount =
                    SentenceSplitter.split(TextNormalizer.normalize(input.text)).size
                        .coerceAtLeast(1)
                val result = active.translate(
                    id = input.id,
                    text = input.text,
                    confidence = input.confidence,
                    bbox = input.bbox,
                    target = target,
                    receiptContext = currentReceiptContext,
                    lineConfidences = blockMembership[input.id]?.map {
                        BlockTranslator.LineConfidence(TextNormalizer.normalize(it.text).trim(), it.confidence)
                    } ?: emptyList(),
                    lines = blockMembership[input.id].orEmpty(),
                )
                currentCoroutineContext().ensureActive()
                AppLog.i("JOB", BlockLogFormatter.format(result, sentenceCount))
                result
            }
            lastTranslateMs = System.currentTimeMillis() - started
            translated
        }
    }

    private fun update(transform: UiState.() -> UiState) {
        val current = _state.value ?: UiState()
        _state.value = current.transform()
    }
    override fun onCleared() {
        val ocr = ocrEngine
        val currentTranslator = translator
        val bitmapLease = baseBitmap
        val alignedLease = alignedBitmap
        jobs.clear()
        ocrEngine = null
        translator = null
        blockTranslator = null
        baseBitmap = null
        alignedBitmap = null
        // viewModelScope is already cancelled by the time onCleared() runs
        // (ViewModelImpl.clear() closes the scope closeable first), so the cleanup
        // must run on a scope that outlives the ViewModel.
        cleanupScope.launch {
            jobs.joinAll()
            runCatching { ocr?.close() }
            runCatching { currentTranslator?.close() }
            alignedLease?.retire()
            bitmapLease?.retire()
        }
        super.onCleared()
    }
}

/**
 * Pure state transform used by NkarlensViewModel.setLensMode. Kept free of Android
 * so the setLensMode contract is testable on the JVM (same seam as JobCoordinator):
 * flips lensActive and clears a stale error, leaving the list state untouched.
 */
internal object LensMode {
    fun apply(state: UiState, active: Boolean): UiState =
        if (state.lensActive == active) state
        else state.copy(lensActive = active, error = null)
}
