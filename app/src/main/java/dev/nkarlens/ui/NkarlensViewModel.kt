package dev.nkarlens.ui

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.viewModelScope
import dev.nkarlens.R
import dev.nkarlens.domain.BlockInput
import dev.nkarlens.domain.Language
import dev.nkarlens.domain.LensState
import dev.nkarlens.domain.TranslatedBlock
import dev.nkarlens.domain.UiState
import dev.nkarlens.image.BitmapLoader
import dev.nkarlens.image.ImagePreprocessor
import dev.nkarlens.lens.LensStateBuilder
import dev.nkarlens.ocr.OcrResult
import dev.nkarlens.ocr.OcrWord
import dev.nkarlens.ocr.TessdataManager
import dev.nkarlens.ocr.OcrConfig
import dev.nkarlens.ocr.PageSegmentation
import dev.nkarlens.ocr.TesseractOcrEngine
import dev.nkarlens.text.ProperNounDetector
import dev.nkarlens.text.TransliterationTarget
import dev.nkarlens.text.ReceiptParser
import dev.nkarlens.text.TextNormalizer
import dev.nkarlens.translate.BlockTranslator
import dev.nkarlens.translate.ModelLocator
import dev.nkarlens.translate.ModelPackInstaller
import dev.nkarlens.translate.NativeTranslatorFactory
import dev.nkarlens.translate.Translator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.jvm.Volatile
class NkarlensViewModel(application: Application) : AndroidViewModel(application) {

    private val app: Application get() = getApplication()

    private val _state = MutableLiveData(
        UiState(status = getApplication<Application>().getString(R.string.status_ready)),
    )
    val state: LiveData<UiState> = _state

    private val _lensState = MutableStateFlow(LensState())
    val lensState: StateFlow<LensState> = _lensState.asStateFlow()
    private val properNounDetector = ProperNounDetector()

    @Volatile private var ocrEngine: TesseractOcrEngine? = null
    @Volatile private var translator: Translator? = null
    @Volatile private var translatorChecked = false
    // engineMutex is non-reentrant: never acquire it while already holding it.
    private val engineMutex = Mutex()
    private val jobs = JobCoordinator(viewModelScope)
    private val cleanupScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val ocrPrefs = getApplication<Application>().getSharedPreferences("ocr", Context.MODE_PRIVATE)

    init {
        val saved = ocrPrefs.getString("psm", null)
        val mode = saved?.let { runCatching { PageSegmentation.valueOf(it) }.getOrNull() } ?: PageSegmentation.AUTO
        update { copy(psmMode = mode) }
    }

    fun cyclePsm() {
        val current = _state.value?.psmMode ?: PageSegmentation.AUTO
        val next = when (current) {
            PageSegmentation.AUTO -> PageSegmentation.SINGLE_BLOCK
            PageSegmentation.SINGLE_BLOCK -> PageSegmentation.SPARSE_TEXT
            PageSegmentation.SINGLE_COLUMN -> PageSegmentation.SPARSE_TEXT
            PageSegmentation.SPARSE_TEXT -> PageSegmentation.AUTO
        }
        ocrPrefs.edit().putString("psm", next.name).apply()
        update { copy(psmMode = next) }
    }
    @Volatile private var availableTargets: Set<String> = emptySet()
    private var sourceBitmap: Bitmap? = null
@Volatile
    private var ocrResult: OcrResult? = null
    @Volatile
    private var currentReceiptContext = false
    private var lastTranslateMs = 0L
    private val parser = ReceiptParser()
    private val blockInputs = mutableListOf<BlockInput>()
    private var blockTranslator: BlockTranslator? = BlockTranslator(translator = null)

    fun analyze(uri: Uri) {
        synchronized(blockInputs) { blockInputs.clear() }
        ocrResult = null
        currentReceiptContext = false
        jobs.launchAnalysis {
            update {
                copy(
                    busy = true,
                    status = app.getString(R.string.status_loading),
                    error = null,
                )
            }
            try {
                val loaded = withContext(Dispatchers.IO) {
                    BitmapLoader(app.contentResolver).load(uri)
                }
                val previous = sourceBitmap
                sourceBitmap = loaded
                previous?.recycle()
                update {
                    copy(
                        image = loaded,
                        blocks = emptyList(),
                        lowConfidence = false,
                        translationAvailable = true,
                        ocrLines = emptyList(),
                        selectedWord = null,
                    )
                }

                update { copy(status = app.getString(R.string.status_ocr)) }
                val engine = ensureOcrEngine() ?: return@launchAnalysis
                val prepared = withContext(Dispatchers.Default) {
                    ImagePreprocessor.preprocess(loaded)
                }
                // Try AUTO and SINGLE_BLOCK, keep the richer/higher-confidence result.
                val candidates = listOf(PageSegmentation.AUTO, PageSegmentation.SINGLE_BLOCK)
                val results = candidates.map { psm ->
                    withContext(Dispatchers.Default) {
                        engine.recognize(prepared, OcrConfig(pageSegmentation = psm))
                    }
                }
                val result = results.maxByOrNull { r ->
                    r.blocks.size * 1000 + r.blocks.sumOf { it.confidence }
                } ?: results.first()
                val chosenPsm = candidates[results.indexOf(result)]
                prepared.recycle()
                ocrResult = result

                if (result.lines.isEmpty()) {
                    update {
                        copy(
                            busy = false,
                            status = app.getString(R.string.status_no_text),
                            ocrEngine = result.engineName,
                            ocrMs = result.elapsedMs,
                            ocrLines = result.lines,
                        )
                    }
                    return@launchAnalysis
                }

                synchronized(blockInputs) {
                    blockInputs.clear()
                    result.blocks.forEachIndexed { index, block ->
                        blockInputs += BlockInput(
                            id = index,
                            text = TextNormalizer.normalize(block.text),
                            confidence = block.confidence,
                            bbox = block.bbox,
                        )
                    }
                }
                currentReceiptContext = result.blocks.any { parser.looksLikeReceipt(it.text) }

                update { copy(status = app.getString(R.string.status_translate)) }
                ensureTranslator()
                val target = _state.value?.language ?: Language.RU
                val translated = withContext(Dispatchers.Default) { translateInputs(target) }

                update {
                    copy(
                        blocks = translated,
                        busy = false,
                        status = buildDoneStatus(result, target),
                        lowConfidence = result.lines.any {
                            it.confidence < TranslatedBlock.LOW_CONFIDENCE
                        },
                        ocrEngine = result.engineName,
                        ocrMs = result.elapsedMs,
                        translateMs = lastTranslateMs,
                        translationAvailable = isTranslationAvailable(target),
                        ocrLines = result.lines,
                        psmMode = chosenPsm,
                    )
                }
            } catch (e: CancellationException) {
                _lensState.value = _lensState.value.copy(busy = false)
                throw e
            } catch (e: OutOfMemoryError) {
                update {
                    copy(
                        busy = false,
                        error = app.getString(R.string.error_image_too_large),
                    )
                }
                return@launchAnalysis
            } catch (e: Exception) {
                val target = _state.value?.language ?: Language.RU
                update {
                    copy(
                        busy = false,
                        status = app.getString(R.string.error_load),
                        error = e.message,
                        translationAvailable = isTranslationAvailable(target),
                    )
                }
            }
        }
    }

    fun setLanguage(language: Language) {
        if (_state.value?.language == language) return
        update { copy(language = language) }
        when {
            jobs.isAnalyzing -> Unit // analyze() reads the language after OCR
            synchronized(blockInputs) { blockInputs.isNotEmpty() } -> retranslate()
        }
    }

    fun toggleExpanded(id: Int) {
        update {
            copy(blocks = blocks.map { block ->
                if (block.id == id) block.copy(isExpanded = !block.isExpanded) else block
            })
        }
    }

    fun selectBlock(id: Int) {
        update {
            copy(blocks = blocks.map { block ->
                block.copy(isSelected = block.id == id)
            })
        }
    }

    fun selectWord(word: OcrWord?) {
        update { copy(selectedWord = word) }
    }

    fun setSelectionTarget(target: TransliterationTarget) {
        update { copy(selectionTarget = target) }
    }

    fun setLensMode(active: Boolean) {
        if (_state.value?.lensActive == active) return
        if (!active) {
            // Task 7 attaches the frame-processing job to launchLens; deactivating
            // must tear down whatever is in flight before the UI leaves Lens.
            jobs.cancelLens()
        }
        update { LensMode.apply(this, active) }
    }

    // Task 7: serialized OCR -> translate pipeline feeding LensState.
    // Returns false when a previous lens job is still running; the frame is
    // dropped (and recycled) so slow translation is never cancelled mid-flight.
    fun processLensFrame(bitmap: Bitmap): Boolean {
        if (jobs.isLensActive) {
            bitmap.recycle()
            return false
        }
        jobs.launchLens {
            _lensState.value = _lensState.value.copy(busy = true, error = null)
            try {
                val engine = ensureOcrEngine()
                if (engine == null) {
                    _lensState.value = _lensState.value.copy(busy = false)
                    return@launchLens
                }
                val prepared = withContext(Dispatchers.Default) {
                    ImagePreprocessor.preprocess(bitmap)
                }
                val result = try {
                    withContext(Dispatchers.Default) {
                        engine.recognize(
                            prepared,
                            OcrConfig(pageSegmentation = _state.value?.psmMode ?: PageSegmentation.AUTO),
                        )
                    }
                } finally {
                    prepared.recycle()
                }

                if (result.blocks.isEmpty()) {
                    // Blurred/black start-up frames yield no text; keep the previous overlay
                    // instead of blanking it.
                    _lensState.value = _lensState.value.copy(busy = false)
                    return@launchLens
                }

                val properFlags = result.blocks.map { properNounDetector.isProperNoun(it.text) }

                ensureTranslator()
                val target = _state.value?.language ?: Language.RU
                val translated = withContext(Dispatchers.Default) {
                    engineMutex.withLock {
                        val active = if (isTranslationAvailable(target)) {
                            blockTranslator ?: BlockTranslator(translator = null)
                        } else {
                            BlockTranslator(translator = null)
                        }
                        result.blocks.mapIndexed { index, ocrBlock ->
                            active.translate(
                                id = index,
                                text = TextNormalizer.normalize(ocrBlock.text),
                                confidence = ocrBlock.confidence,
                                bbox = ocrBlock.bbox,
                                target = target,
                                receiptContext = false,
                                isProperNoun = properFlags[index],
                            )
                        }
                    }
                }

                val built = LensStateBuilder.build(result, translated)
                _lensState.value = built.copy(busy = false)
            } catch (e: CancellationException) {
                _lensState.value = _lensState.value.copy(busy = false)
                throw e
            } catch (e: OutOfMemoryError) {
                _lensState.value = _lensState.value.copy(
                    busy = false,
                    error = app.getString(R.string.error_image_too_large),
                )
            } catch (e: Exception) {
                _lensState.value = _lensState.value.copy(
                    busy = false,
                    error = app.getString(R.string.lens_camera_error),
                )
            } finally {
                bitmap.recycle()
            }
        }
        return true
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

    fun installModelPack(uri: Uri) {
        if (_state.value?.busy == true) return
        jobs.launchInstall {
            update {
                copy(
                    busy = true,
                    status = app.getString(R.string.status_model_installing),
                    error = null,
                )
            }
            try {
                val result = withContext(Dispatchers.IO) {
                    val input = app.contentResolver.openInputStream(uri)
                        ?: throw IllegalStateException("Не удалось открыть архив")
                    input.use {
                        ModelPackInstaller.install(it, ModelLocator.nmtRoot(app))
                    }
                }
                resetTranslator()
                val hasInputs = synchronized(blockInputs) { blockInputs.isNotEmpty() }
                if (hasInputs) {
                    retranslate()
                } else {
                    val installed = result.installedTargets
                        .sorted()
                        .joinToString(", ") { it.uppercase() }
                    val skipped = result.skippedTargets
                        .sorted()
                        .joinToString(", ") { it.uppercase() }
                    val status = if (skipped.isEmpty()) {
                        app.getString(R.string.status_model_installed, installed)
                    } else {
                        app.getString(R.string.status_model_installed_skipped, installed, skipped)
                    }
                    update {
                        copy(
                            busy = false,
                            status = status,
                            translationAvailable = false,
                        )
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                update {
                    copy(
                        busy = false,
                        status = app.getString(
                            R.string.error_model_install,
                            e.message ?: "",
                        ),
                        error = e.message,
                    )
                }
            }
        }
    }

    fun buildShareText(): String {
        val current = _state.value ?: return ""
        if (current.blocks.isEmpty()) return ""
        val targetName = if (current.language == Language.RU) "русский" else "английский"
        return buildString {
            appendLine("Nkarlens — армянский → $targetName")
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
                    status = app.getString(R.string.status_translate),
                    error = null,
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
                        status = buildDoneStatus(ocrResult, target),
                        translateMs = lastTranslateMs,
                        translationAvailable = isTranslationAvailable(target),
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val target = _state.value?.language ?: Language.RU
                update {
                    copy(
                        busy = false,
                        status = app.getString(R.string.error_translate, e.message ?: ""),
                        error = e.message,
                        translationAvailable = isTranslationAvailable(target),
                    )
                }
            }
        }
    }

    private suspend fun ensureOcrEngine(): TesseractOcrEngine? {
        if (jobs.isCleared) return null
        ocrEngine?.let { return it }
        return engineMutex.withLock {
            if (jobs.isCleared) return@withLock null
            ocrEngine?.let { return@withLock it }
            var created: TesseractOcrEngine? = null
            var published = false
            try {
                created = withContext(Dispatchers.IO) {
                    val dataDir = TessdataManager.ensure(app)
                    TesseractOcrEngine(dataDir).also { engine ->
                        // Publish to the outer var so the finally can close it even if
                        // cancellation lands before withContext returns.
                        created = engine
                        engine.initialize()
                    }
                }
                if (!jobs.isCleared) {
                    ocrEngine = created
                    published = true
                }
            } finally {
                // Cancellation/initialize failure after construction: the engine was never
                // stored, so release the native object here instead of leaking it.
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
            translatorChecked = true
            val root = ModelLocator.nmtRoot(app)
            ModelLocator.cleanupStaleArtifacts(root)
            availableTargets = ModelLocator.availableTargets(root)
            if (availableTargets.isEmpty()) {
                translator = null
                blockTranslator = BlockTranslator(translator = null)
                return@withLock
            }
            var created: Translator? = null
            var published = false
            try {
                created = withContext(Dispatchers.Default) {
                    NativeTranslatorFactory.create(root).also { created = it }
                }
                if (!jobs.isCleared) {
                    blockTranslator = BlockTranslator(translator = created)
                    translator = created
                    published = true
                }
            } finally {
                // Cancellation after the factory returned: the translator was never stored,
                // so close it here; also restore the check flag as the old catch path did.
                if (!published) {
                    translatorChecked = false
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
            blockTranslator = BlockTranslator(translator = null)
            if (old != null) {
                withContext(Dispatchers.Default) {
                    runCatching { old.close() }
                }
            }
        }
    }

    private fun isTranslationAvailable(target: Language): Boolean {
        val currentTranslator = translator ?: return false
        return target.code in availableTargets && currentTranslator.isHealthy(target.code)
    }

    private suspend fun translateInputs(target: Language): List<TranslatedBlock> {
        val inputs = synchronized(blockInputs) { blockInputs.toList() }
        val started = System.currentTimeMillis()
        return engineMutex.withLock {
            val active = if (isTranslationAvailable(target)) {
                blockTranslator ?: BlockTranslator(translator = null)
            } else {
                BlockTranslator(translator = null)
            }
            val translated = inputs.map { input ->
                active.translate(
                    id = input.id,
                    text = input.text,
                    confidence = input.confidence,
                    bbox = input.bbox,
                    target = target,
                    receiptContext = currentReceiptContext,
                )
            }
            lastTranslateMs = System.currentTimeMillis() - started
            translated
        }
    }

    private fun buildDoneStatus(result: OcrResult?, target: Language): String {
        val ocr = result?.let {
            app.getString(R.string.ocr_engine_format, it.engineName, it.elapsedMs)
        }
        return if (isTranslationAvailable(target)) {
            val translate = app.getString(
                R.string.translate_engine_format,
                translator?.name ?: "—",
                lastTranslateMs,
            )
            listOfNotNull(app.getString(R.string.status_done), ocr, translate)
                .joinToString(" · ")
        } else {
            listOfNotNull(
                app.getString(R.string.status_translation_unavailable),
                ocr,
            ).joinToString(" · ")
        }
    }

    private fun update(transform: UiState.() -> UiState) {
        val current = _state.value ?: UiState()
        _state.value = current.transform()
    }
    override fun onCleared() {
        val ocr = ocrEngine
        val currentTranslator = translator
        val bitmap = sourceBitmap
        jobs.clear()
        ocrEngine = null
        translator = null
        blockTranslator = null
        sourceBitmap = null
        // viewModelScope is already cancelled by the time onCleared() runs
        // (ViewModelImpl.clear() closes the scope closeable first), so the cleanup
        // must run on a scope that outlives the ViewModel.
        cleanupScope.launch {
            jobs.joinAll()
            runCatching { ocr?.close() }
            runCatching { currentTranslator?.close() }
            bitmap?.recycle()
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
