package dev.nkarlens.ui

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatDelegate
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.PopupMenu
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.os.LocaleListCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.widget.ImageViewCompat
import androidx.core.widget.TextViewCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import dev.nkarlens.BuildConfig
import dev.nkarlens.R
import dev.nkarlens.common.AppLog
import dev.nkarlens.common.LogFileStore
import dev.nkarlens.common.OcrDebugConfig
import dev.nkarlens.databinding.ActivityMainBinding
import dev.nkarlens.domain.ArmenianTextFilter
import dev.nkarlens.domain.FrameEditSession
import dev.nkarlens.domain.Language
import dev.nkarlens.domain.LensOverlayItem
import dev.nkarlens.domain.LensStage
import dev.nkarlens.domain.TranslatedBlock
import dev.nkarlens.image.BitmapLoader
import dev.nkarlens.lens.DebugLiveFrames
import dev.nkarlens.lens.FrameSharpness
import dev.nkarlens.lens.StartupSharpnessGate
import dev.nkarlens.livetest.LensLiveTestSession
import dev.nkarlens.livetest.LensLiveTestStore
import dev.nkarlens.ocr.OcrProgress
import dev.nkarlens.ocr.OcrResult
import dev.nkarlens.spell.NormalizerPreferences
import dev.nkarlens.text.TextNormalizer
import dev.nkarlens.text.supportsTransliteration
import dev.nkarlens.text.transliterationTarget
import dev.nkarlens.translate.ModelLocator
import dev.nkarlens.translate.PivotBenchmark
import dev.nkarlens.tts.SharedPreferencesTtsPreferences
import dev.nkarlens.tts.SystemTtsEngine
import dev.nkarlens.tts.TtsController
import dev.nkarlens.tts.TtsEngineRegistry
import dev.nkarlens.tts.TtsState
import java.io.File
import java.text.DecimalFormatSymbols
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var adapter: BlockAdapter
    private val viewModel: NkarlensViewModel by viewModels()
    private var cameraUri: android.net.Uri? = null
    private var lastImageUri: Uri? = null
    private lateinit var mainScreenCopy: MainScreenCopy
    private lateinit var uiLanguageStore: UiLanguageStore
    private lateinit var ttsController: TtsController
    private var speakingBlockId: Int? = null
    private var debugReceiverRegistered = false
    private val debugAnalyzeReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (!BuildConfig.DEBUG) return
            val path = intent?.getStringExtra("path")?.takeIf { it.isNotBlank() } ?: return
            val file = File(path)
            if (!file.isFile) {
                AppLog.w("JOB", "debug broadcast photo not found: $path")
                return
            }
            val uri = Uri.fromFile(file)
            lastImageUri = uri
            AppLog.i("JOB", "DEBUG-ONLY broadcast photo: $path")
            viewModel.analyze(uri)
        }
    }
    private lateinit var editBackCallback: OnBackPressedCallback
    private lateinit var alignBackCallback: OnBackPressedCallback
    private lateinit var lensBackCallback: OnBackPressedCallback
    private var wasAlignActive = false
    private var cameraPermissionRequested = false

    @Volatile
    private var lensFrozen = false
    private var frozenBitmap: Bitmap? = null
    private var debugSharpnessThreshold: Double? = null
    @Volatile
    private var lensLiveTest: LensLiveTestSession? = null
    private var lensLiveTestJob: Job? = null
    private val lensLiveTestStore by lazy {
        LensLiveTestStore(getExternalFilesDir(null) ?: filesDir)
    }

    private val takePicture = registerForActivityResult(
        ActivityResultContracts.TakePicture(),
    ) { success ->
        if (success) {
            cameraUri?.let { uri ->
                lastImageUri = uri
                viewModel.analyze(uri)
            }
        }
    }

    private val pickGallery = registerForActivityResult(
        ActivityResultContracts.GetContent(),
    ) { uri ->
        uri?.let {
            lastImageUri = it
            viewModel.analyze(it)
        }
    }

    private val installModelPack = registerForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        uri?.let(viewModel::installModelPack)
    }

    private val requestCameraPermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            if (viewModel.state.value?.lensActive == true) {
                startCameraOrShowError("permission")
            } else {
                openCamera()
            }
        } else if (viewModel.state.value?.lensActive == true) {
            showLensPermissionError()
        } else {
            showCameraPermissionDialog()
        }
    }

    override fun attachBaseContext(newBase: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            val saved = UiLanguageStore(
                newBase.getSharedPreferences(UiLanguageStore.FILE, MODE_PRIVATE),
            ).load()
            AppCompatDelegate.setApplicationLocales(
                LocaleListCompat.forLanguageTags(saved.tag),
            )
        }
        super.attachBaseContext(newBase)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        uiLanguageStore = UiLanguageStore(
            getSharedPreferences(UiLanguageStore.FILE, MODE_PRIVATE),
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            applySavedUiLanguageIfNeeded()
        }
        mainScreenCopy = buildMainScreenCopy()
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        editBackCallback = object : OnBackPressedCallback(false) {
            override fun handleOnBackPressed() { showEditBackDialog() }
        }
        onBackPressedDispatcher.addCallback(this, editBackCallback)

        alignBackCallback = object : OnBackPressedCallback(false) {
            override fun handleOnBackPressed() { viewModel.cancelAlignment() }
        }
        onBackPressedDispatcher.addCallback(this, alignBackCallback)

        lensBackCallback = object : OnBackPressedCallback(false) {
            override fun handleOnBackPressed() { exitLens() }
        }
        onBackPressedDispatcher.addCallback(this, lensBackCallback)

        AppLog.init(
            LogFileStore(File(filesDir, "logs"), "nkarlens.log", 2_000_000, System::currentTimeMillis),
        ) { level, tag, msg ->
            android.util.Log.println(levelPriority(level), tag, msg)
        }
        AppLog.i(
            "APP",
            "start version=${BuildConfig.VERSION_NAME} model=${Build.MODEL} " +
                "android=${Build.VERSION.RELEASE} sdk=${Build.VERSION.SDK_INT}",
        )
        if (BuildConfig.DEBUG) {
            ContextCompat.registerReceiver(
                this,
                debugAnalyzeReceiver,
                IntentFilter(DEBUG_ANALYZE_ACTION),
                ContextCompat.RECEIVER_EXPORTED,
            )
            debugReceiverRegistered = true
        }

        val normalizerPreferences = NormalizerPreferences(
            getSharedPreferences(NormalizerPreferences.FILE, MODE_PRIVATE),
        )
        adapter = BlockAdapter(
            object : BlockAdapter.Callbacks {
                override fun onSelect(id: Int) = viewModel.selectBlock(id)
                override fun onToggle(id: Int) = viewModel.toggleExpanded(id)
                override fun onAccurate(block: TranslatedBlock) = viewModel.retranslateAccurate(block.id)
                override fun onSpeak(block: TranslatedBlock) = speakBlock(block)
                override fun onMore(block: TranslatedBlock, anchor: View) =
                    showBlockMenu(block, anchor)
                override fun onRetry(block: TranslatedBlock) = viewModel.retryBlock(block.id)
            },
            showCorrectedOriginal = { normalizerPreferences.showCorrectedOriginal },
        )

        binding.blocksList.layoutManager = LinearLayoutManager(this)
        binding.blocksList.adapter = adapter

        binding.photoBox.onBlockTap = { id -> openPhotoViewer(id) }
        binding.previewExpand.setOnClickListener {
            openPhotoViewer(viewModel.state.value?.blocks?.firstOrNull { it.isSelected }?.id)
        }

        binding.editFrames.setOnClickListener { viewModel.setEditMode(true) }
        binding.alignPhoto.setOnClickListener { viewModel.setAlignmentMode(true) }
        binding.resetAlign.setOnClickListener { viewModel.resetAlignment() }
        binding.alignApply.setOnClickListener { viewModel.applyAlignment() }
        binding.alignCancel.setOnClickListener { viewModel.cancelAlignment() }
        binding.alignReset.setOnClickListener { viewModel.resetAlignment() }
        binding.alignView.onCornerMoved = { index, x, y ->
            viewModel.updateAlignmentCorner(index, x, y)
        }

        binding.takePhoto.setOnClickListener { openCamera() }
        binding.pickGallery.setOnClickListener { pickGallery.launch("image/*") }
        binding.statusRetry.setOnClickListener { retryLastAction() }
        binding.modelMissingInstall.setOnClickListener {
            AppLog.i("PACK", "model card install tap enabled=${binding.modelMissingInstall.isEnabled}")
            launchModelPicker()
        }
        binding.modelMissingCard.setOnClickListener {
            AppLog.i("PACK", "model card tap")
            launchModelPicker()
        }
        binding.languageRu.contentDescription =
            getString(R.string.language_content_desc) + ": " + getString(R.string.language_ru)
        binding.languageEn.contentDescription =
            getString(R.string.language_content_desc) + ": " + getString(R.string.language_en)
        binding.languageRu.setOnClickListener { viewModel.setLanguage(Language.RU) }
        binding.languageEn.setOnClickListener { viewModel.setLanguage(Language.EN) }

        binding.modeFull.setOnClickListener { exitLens() }
        binding.modeLens.setOnClickListener { enterLens() }
        binding.menuButton.setOnClickListener { showOverflowMenu(it) }

        binding.copyAll.setOnClickListener { copyText(viewModel.buildShareText(this@MainActivity)) }
        binding.shareAll.setOnClickListener { shareText(viewModel.buildShareText(this@MainActivity)) }

        binding.lensTorch.setOnClickListener { toggleTorch() }
        binding.lensTorchIcon.setOnClickListener { toggleTorch() }
        binding.lensShutter.setOnClickListener { captureNow() }
        updateLensControls()

        val prefs = SharedPreferencesTtsPreferences(getSharedPreferences("tts", MODE_PRIVATE))
        val registry = TtsEngineRegistry(listOf(SystemTtsEngine(applicationContext)), prefs)
        ttsController = TtsController(registry)
        lifecycleScope.launch { ttsController.refresh() }

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                ttsController.state.collect { state ->
                    if (state is TtsState.Speaking) {
                        adapter.setSpeakingBlock(speakingBlockId)
                    } else {
                        speakingBlockId = null
                        adapter.setSpeakingBlock(null)
                    }
                }
            }
        }

        binding.overlayView.callbacks = object : OverlayView.Callbacks {
            override fun onBlockTap(item: LensOverlayItem) {
                viewModel.translateLensBlock(item)
            }

            override fun onSpeakBlock(item: LensOverlayItem) {
                speakOriginal(item.originalText)
            }
        }

        // v1.4 frame editor wiring: touches go through the pure session
        // reducer in the ViewModel; buttons commit / cancel / re-recognize.
        binding.editView.onEditEvent = viewModel::editTouch
        binding.editDone.setOnClickListener { viewModel.exitEdit(true) }
        binding.editCancel.setOnClickListener { viewModel.exitEdit(false) }
        binding.editRerecognize.setOnClickListener {
            viewModel.editState.value.selectedFrameId?.let(viewModel::rerecognizeFrame)
        }
        binding.editDelete.setOnClickListener {
            viewModel.editState.value.selectedFrameId?.let(viewModel::deleteEditFrame)
        }
        binding.editCreate.setOnClickListener { viewModel.addEditFrame() }

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.editState.collect { state ->
                    binding.editView.setSession(state, viewModel.state.value?.image)
                    val selected = state.selectedFrameId
                    if (selected != null) {
                        val composed = FrameEditSession.composedText(state, selected)
                        binding.editFrameText.text =
                            composed?.takeIf { it.isNotBlank() }
                                ?: getString(R.string.edit_frame_empty)
                        binding.editRerecognize.visibility = View.VISIBLE
                        binding.editDelete.visibility = View.VISIBLE
                        binding.editCreate.visibility = View.GONE
                    } else {
                        // Device finding 1: empty selection is a hint plus a
                        // button, not a dead end for gesture discovery.
                        binding.editFrameText.text = getString(R.string.edit_hint)
                        binding.editRerecognize.visibility = View.GONE
                        binding.editDelete.visibility = View.GONE
                        binding.editCreate.visibility = View.VISIBLE
                    }
                    binding.editPanel.visibility = View.VISIBLE
                    // Review Focus 2: commit is blocked while a re-recognition
                    // is in flight; cancel stays available.
                    binding.editDone.isEnabled = state.busyFrameId == null
                }
            }
        }

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.lensState.collect { state ->
                    binding.overlayView.setTransliterationTarget(
                        (viewModel.state.value?.language ?: Language.RU).transliterationTarget(),
                    )
                    binding.overlayView.setItems(
                        state.items,
                        state.frameWidth,
                        state.frameHeight,
                        state.rotationHint,
                        state.translatingIds,
                    )
                    if (state.items.isNotEmpty()) {
                        lensLiveTest?.firstText()
                    }
                    // DF3: render the capture-in-progress banner. Error wins over
                    // busy (matches the previous "error takes priority" behaviour).
                    // isCapture gates the banner: the live path also flips busy=true
                    // during every OCR cycle, and that must not show «Стоп-кадр»
                    // (battery feedback: «слишком часто пишется стоп-кадр»).
                    when {
                        binding.lensErrorPanel.visibility == View.VISIBLE ->
                            binding.lensStatus.visibility = View.GONE
                        state.error != null -> {
                            binding.lensStatus.text = state.error?.format(this@MainActivity) ?: ""
                            binding.lensStatus.visibility = View.VISIBLE
                        }
                        state.busy && state.isCapture -> {
                            binding.lensStatus.text = getString(R.string.lens_capture_busy)
                            binding.lensStatus.visibility = View.VISIBLE
                        }
                        state.noText -> {
                            binding.lensStatus.text = getString(R.string.status_no_text)
                            binding.lensStatus.visibility = View.VISIBLE
                        }
                        state.stage != null && state.items.isEmpty() -> {
                            binding.lensStatus.setText(
                                when (state.stage) {
                                    LensStage.STARTING -> R.string.lens_starting
                                    LensStage.SEARCHING -> R.string.lens_stage_searching
                                    LensStage.TEXT_FOUND -> R.string.lens_stage_text_found
                                    LensStage.ARMENIAN_FOUND -> R.string.lens_stage_armenian_found
                                },
                            )
                            binding.lensStatus.visibility = View.VISIBLE
                        }
                        else -> binding.lensStatus.visibility = View.GONE
                    }
                    if (binding.lensErrorPanel.visibility != View.VISIBLE) {
                        binding.lensHint.visibility =
                            if (state.noText || (state.busy && state.isCapture) ||
                                (state.stage != null && state.items.isEmpty())
                            ) {
                                View.GONE
                            } else {
                                View.VISIBLE
                            }
                    }
                    binding.lensShutter.isEnabled = state.shutterEnabled(lensFrozen)
                }
            }
        }

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.lensEvents.collect { event ->
                    if (event is LensEvent.ModelMissing) {
                        binding.lensMessageBar.show(
                            getString(R.string.model_missing_short),
                            getString(R.string.install),
                        ) { launchModelPicker() }
                    }
                }
            }
        }

        viewModel.state.observe(this) { render(it) }
        applyDebugOcrConfig()
        applyDebugLensConfig()
        if (!maybeInjectDebugLensLive()) {
            maybeInjectDebugPhotoImage()
            maybeInjectDebugLensImage()
            maybeRunDebugPivot()
        }
    }

    /**
     * DEBUG-ONLY: adb shell am start ... --es dev.nkarlens.DEBUG_PIVOT_TEXT "Բարև"
     * or --es dev.nkarlens.DEBUG_PIVOT_FILE /sdcard/Download/pivot-lines.txt
     * Download hy-en and en-ru CT2 packs into models/nmt first. Remove with
     * PivotBenchmark before release.
     */
    private fun maybeRunDebugPivot() {
        if (!BuildConfig.DEBUG) return
        val text = intent.getStringExtra(DEBUG_PIVOT_TEXT)?.takeIf { it.isNotBlank() }
        val file = intent.getStringExtra(DEBUG_PIVOT_FILE)
            ?.let(::File)
            ?.takeIf { it.isFile }
        if (text == null && file == null) return
        val limit = intent.getIntExtra(DEBUG_PIVOT_LIMIT, 64)
        lifecycleScope.launch(Dispatchers.IO) {
            val root = ModelLocator.nmtRoot(this@MainActivity)
            if (file != null) {
                val output = File(getExternalFilesDir(null) ?: filesDir, "pivot-benchmark.tsv")
                AppLog.i("PIVOT", "DEBUG-ONLY benchmark file=${file.absolutePath} limit=$limit")
                PivotBenchmark.runFile(root, file, output, limit)
            } else if (text != null) {
                AppLog.i("PIVOT", "DEBUG-ONLY benchmark text='${text.take(40)}'")
                PivotBenchmark.run(root, text)
            }
        }
    }

    private fun applyDebugOcrConfig() {
        if (!BuildConfig.DEBUG) return
        OcrDebugConfig.skipTranslate = intent.getBooleanExtra(DEBUG_OCR_SKIP_TRANSLATE, false)
        if (intent.hasExtra(DEBUG_OCR_THREADS)) {
            OcrDebugConfig.intraOpThreads = intent.getIntExtra(DEBUG_OCR_THREADS, 2).coerceIn(1, 8)
        }
        if (intent.hasExtra(DEBUG_OCR_INTER_THREADS)) {
            OcrDebugConfig.interOpThreads = intent.getIntExtra(DEBUG_OCR_INTER_THREADS, 1).coerceIn(1, 8)
        }
        if (intent.hasExtra(DEBUG_OCR_DET_INTRA)) {
            OcrDebugConfig.detIntraOpThreads = intent.getIntExtra(DEBUG_OCR_DET_INTRA, 2).coerceIn(1, 8)
        }
        if (intent.hasExtra(DEBUG_OCR_REC_INTRA)) {
            OcrDebugConfig.recIntraOpThreads = intent.getIntExtra(DEBUG_OCR_REC_INTRA, 2).coerceIn(1, 8)
        }
        if (intent.hasExtra(DEBUG_OCR_DET_INTER)) {
            OcrDebugConfig.detInterOpThreads = intent.getIntExtra(DEBUG_OCR_DET_INTER, 1).coerceIn(1, 8)
        }
        if (intent.hasExtra(DEBUG_OCR_REC_INTER)) {
            OcrDebugConfig.recInterOpThreads = intent.getIntExtra(DEBUG_OCR_REC_INTER, 1).coerceIn(1, 8)
        }
        if (intent.hasExtra(DEBUG_OCR_ARENA)) {
            OcrDebugConfig.cpuMemArena = intent.getBooleanExtra(DEBUG_OCR_ARENA, true)
        }
        if (intent.hasExtra(DEBUG_OCR_MEM_PATTERN)) {
            OcrDebugConfig.memoryPattern = intent.getBooleanExtra(DEBUG_OCR_MEM_PATTERN, true)
        }
        intent.getStringExtra(DEBUG_OCR_OPT_LEVEL)?.let { OcrDebugConfig.optimizationLevel = it }
        intent.getStringExtra(DEBUG_OCR_EXEC_MODE)?.let { OcrDebugConfig.executionMode = it }
        intent.getStringExtra(DEBUG_OCR_EP)?.let { OcrDebugConfig.executionProvider = it }
        intent.getStringExtra(DEBUG_OCR_NNAPI_FLAGS)?.let { OcrDebugConfig.nnapiFlags = it }
        if (intent.hasExtra(DEBUG_OCR_VERBOSE)) {
            OcrDebugConfig.ortVerbose = intent.getBooleanExtra(DEBUG_OCR_VERBOSE, false)
        }
        intent.getIntExtra(DEBUG_PHOTO_DET_LONG_SIDE, 0).takeIf { it > 0 }?.let {
            OcrDebugConfig.photoDetLongSide = it
        }
        intent.getIntExtra(DEBUG_CAPTURE_DET_LONG_SIDE, 0).takeIf { it > 0 }?.let {
            OcrDebugConfig.captureDetLongSide = it
        }
        AppLog.i(
            "OcrPerf",
            "debug config intra=${OcrDebugConfig.intraOpThreads} inter=${OcrDebugConfig.interOpThreads} " +
                "detIntra=${OcrDebugConfig.detIntraOpThreads} recIntra=${OcrDebugConfig.recIntraOpThreads} " +
                "detInter=${OcrDebugConfig.detInterOpThreads} recInter=${OcrDebugConfig.recInterOpThreads} " +
                "arena=${OcrDebugConfig.cpuMemArena} memPattern=${OcrDebugConfig.memoryPattern} " +
                "opt=${OcrDebugConfig.optimizationLevel} exec=${OcrDebugConfig.executionMode} " +
                "ep=${OcrDebugConfig.executionProvider} nnapiFlags=${OcrDebugConfig.nnapiFlags} " +
                "ortVerbose=${OcrDebugConfig.ortVerbose} " +
                "photoDet=${OcrDebugConfig.photoDetLongSide} captureDet=${OcrDebugConfig.captureDetLongSide}",
        )
    }

    /**
     * DEBUG-ONLY: override the live detection long side or the startup
     * sharpness threshold from adb extras. Both affect later analysis only.
     */
    private fun applyDebugLensConfig() {
        if (!BuildConfig.DEBUG) return
        intent.getIntExtra(DEBUG_LENS_DET_LONG_SIDE, 0)
            .takeIf { it > 0 }
            ?.let { viewModel.liveDetLongSide = it }
        debugSharpnessThreshold = intent
            .getDoubleExtra(DEBUG_LENS_SHARPNESS, Double.NaN)
            .takeUnless { it.isNaN() }
    }

    /**
     * DEBUG-ONLY: feed a fixed image through the real photo analysis path.
     * Usage: adb shell am start -n dev.nkarlens/.ui.MainActivity \
     *   --es dev.nkarlens.DEBUG_PHOTO_IMAGE /sdcard/Download/sample.jpg
     * The image goes through the same OCR/translate pipeline as a gallery
     * pick, without the gallery picker. Remove before release.
     */
    private fun maybeInjectDebugPhotoImage() {
        if (!BuildConfig.DEBUG) return
        val path = intent.getStringExtra(DEBUG_PHOTO_IMAGE) ?: return
        val file = File(path)
        if (!file.isFile) {
            AppLog.w("JOB", "debug photo not found: $path")
            return
        }
        val uri = Uri.fromFile(file)
        lastImageUri = uri
        AppLog.i("JOB", "DEBUG-ONLY injected photo: $path")
        viewModel.analyze(uri)
    }

    /**
     * DEBUG-ONLY: feed a fixed image through the real Lens capture path.
     * Usage: adb shell am start -n dev.nkarlens/.ui.MainActivity \
     *   --es dev.nkarlens.DEBUG_LENS_IMAGE /sdcard/Pictures/sample.jpg
     * Keep until Lens OCR/translation stabilizes; remove before release.
     */
    private fun maybeInjectDebugLensImage() {
        if (!BuildConfig.DEBUG) return
        val path = intent.getStringExtra(DEBUG_LENS_IMAGE) ?: return
        val file = File(path)
        if (!file.isFile) {
            AppLog.w("LENS", "debug image not found: $path")
            return
        }
        val bitmap = runCatching {
            BitmapLoader(contentResolver).load(Uri.fromFile(file), 4096)
        }.getOrNull() ?: run {
            AppLog.w("LENS", "debug image decode failed: $path")
            return
        }
        AppLog.i("LENS", "DEBUG-ONLY injected image: $path ${bitmap.width}x${bitmap.height}")
        viewModel.setLensMode(true)
        syncViewVisibility()
        onLensCaptured(bitmap)
    }

    /**
     * DEBUG-ONLY: run a fixed photo through the live gate, OCR and report
     * writer without starting CameraX. Usage:
     * adb shell am start -S -n dev.nkarlens/.ui.MainActivity \
     *   --es dev.nkarlens.DEBUG_LENS_LIVE /sdcard/Android/data/dev.nkarlens/files/photo.jpg
     * Optional: --ez dev.nkarlens.DEBUG_LENS_WARMUP false.
     */
    private fun maybeInjectDebugLensLive(): Boolean {
        if (!BuildConfig.DEBUG) return false
        val path = intent.getStringExtra(DEBUG_LENS_LIVE) ?: return false
        val warmup = intent.getBooleanExtra(DEBUG_LENS_WARMUP, true)
        val file = File(path)
        if (!file.isFile) {
            AppLog.w("LENS", "live test photo not found: $path")
            val session = beginLensLiveTest("injected", path)
            session.aborted("photo_missing")
            finishLensLiveTest("fail", session)
            return true
        }

        lensLiveTestJob?.cancel()
        lensLiveTestJob = lifecycleScope.launch(Dispatchers.Default) {
            val source = runCatching {
                BitmapLoader(contentResolver).load(Uri.fromFile(file), 4096)
            }.getOrNull()
            if (source == null) {
                AppLog.w("LENS", "live test decode failed: $path")
                val session = beginLensLiveTest("injected", path)
                session.aborted("decode_failed")
                finishLensLiveTest("fail", session)
                return@launch
            }

            val session = beginLensLiveTest("injected", path)
            session.setDetLongSide(viewModel.liveDetLongSide)
            withContext(Dispatchers.Main) {
                viewModel.setLensMode(true)
                syncViewVisibility()
                viewModel.lensCameraReady()
                session.lensEntered()
            }

            val sharp = runCatching { DebugLiveFrames.prepare(source) }.getOrNull()
            source.recycle()
            if (sharp == null) {
                AppLog.w("LENS", "live test frame prepare failed: $path")
                session.aborted("frame_prepare_failed")
                finishLensLiveTest("fail", session)
                return@launch
            }

            val analyzer = dev.nkarlens.lens.FrameAnalyzer(
                onFrame = { bitmap ->
                    viewModel.processLensFrame(
                        bitmap,
                        ::onLensProgress,
                        ::onLensResult,
                        ::onLensOcrStarted,
                    )
                },
                hasText = { viewModel.lensState.value.items.isNotEmpty() },
                sharpnessGate = StartupSharpnessGate(threshold = effectiveSharpnessThreshold()),
                onBlurrySkip = { lensLiveTest?.blurrySkipped(it) },
            )

            if (warmup) {
                val warm = DebugLiveFrames.blur(sharp)
                val warmAt = System.currentTimeMillis()
                session.frame(0, frameSharpness(warm))
                analyzer.analyzeInjected(warm)
                awaitLensIdle(5000)
                val remaining = 1600 - (System.currentTimeMillis() - warmAt)
                if (remaining > 0) delay(remaining)
            }

            session.frame(1, frameSharpness(sharp))
            analyzer.analyzeInjected(sharp)
            val found = awaitLensText(30_000)
            if (found) session.firstText() else session.timeout()
            finishLensLiveTest(if (found) "pass" else "timeout", session)
        }
        return true
    }

    private fun startCameraLensLiveTest() {
        if (!BuildConfig.DEBUG) return
        lensLiveTestJob?.cancel()
        val session = beginLensLiveTest("camera", null)
        session.setDetLongSide(viewModel.liveDetLongSide)
        enterLens()
        lensLiveTestJob = lifecycleScope.launch {
            val found = awaitLensText(30_000)
            if (found) session.firstText() else session.timeout()
            finishLensLiveTest(if (found) "pass" else "timeout", session)
        }
    }

    private fun beginLensLiveTest(mode: String, photo: String?): LensLiveTestSession {
        val session = LensLiveTestSession(
            mode = mode,
            photo = photo,
            device = "${Build.MANUFACTURER} ${Build.MODEL}",
            app = BuildConfig.VERSION_NAME,
        )
        lensLiveTest = session
        session.event("test_started", "mode=$mode")
        AppLog.i("LENS", "live test started mode=$mode photo=${photo ?: "-"}")
        return session
    }

    private fun finishLensLiveTest(result: String, session: LensLiveTestSession) {
        if (lensLiveTest === session) {
            lensLiveTest = null
        }
        session.event("finish", "result=$result")
        val json = session.toJson(result)
        lifecycleScope.launch {
            val file = runCatching {
                withContext(Dispatchers.IO) {
                    lensLiveTestStore.write(System.currentTimeMillis(), json)
                }
            }.getOrNull()
            if (isFinishing || isDestroyed) return@launch
            if (file == null) {
                AppLog.w("LENS", "live test write failed")
                AlertDialog.Builder(this@MainActivity)
                    .setTitle(R.string.lens_live_test_title)
                    .setMessage(R.string.lens_live_test_write_failed)
                    .setPositiveButton(android.R.string.ok, null)
                    .show()
            } else {
                AppLog.i("LENS", "live test result=$result json=${file.absolutePath}")
                AlertDialog.Builder(this@MainActivity)
                    .setTitle(R.string.lens_live_test_title)
                    .setMessage(
                        getString(
                            R.string.lens_live_test_result,
                            result,
                            file.absolutePath,
                        ),
                    )
                    .setPositiveButton(android.R.string.ok, null)
                    .show()
            }
        }
    }

    private suspend fun awaitLensIdle(timeoutMs: Long) {
        val deadline = System.currentTimeMillis() + timeoutMs
        var sawBusy = false
        while (System.currentTimeMillis() < deadline) {
            if (viewModel.lensState.value.busy) {
                sawBusy = true
            } else if (sawBusy) {
                return
            }
            delay(50)
        }
    }

    private suspend fun awaitLensText(timeoutMs: Long): Boolean {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (viewModel.lensState.value.items.isNotEmpty()) return true
            delay(100)
        }
        return viewModel.lensState.value.items.isNotEmpty()
    }

    private fun onLensProgress(progress: OcrProgress) {
        val session = lensLiveTest ?: return
        when (progress) {
            is OcrProgress.Detected -> session.detected(progress.boxes, progress.detMs)
            is OcrProgress.LineRecognized ->
                session.lineRecognized(
                    progress.text,
                    ArmenianTextFilter.hasArmenian(progress.text),
                )
        }
    }

    private fun onLensResult(result: OcrResult) {
        val session = lensLiveTest ?: return
        session.ocrDone(
            result.blocks.size,
            result.blocks.map { TextNormalizer.normalize(it.text) },
        )
    }

    private fun onLensOcrStarted() {
        lensLiveTest?.ocrStarted()
    }

    private fun effectiveSharpnessThreshold(): Double =
        debugSharpnessThreshold ?: StartupSharpnessGate.DEFAULT_THRESHOLD

    private fun frameSharpness(bitmap: Bitmap): Double =
        FrameSharpness.score(
            FrameSharpness.fromBitmap(bitmap),
            bitmap.width,
            bitmap.height,
        )

    private fun showOverflowMenu(anchor: View) {
        val popup = PopupMenu(this, anchor)
        popup.menuInflater.inflate(R.menu.menu_main, popup.menu)
        popup.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                R.id.action_settings -> showSettings()
                R.id.action_send_log -> sendLog()
                R.id.action_about -> showAbout()
                R.id.action_lens_live_test -> startCameraLensLiveTest()
                else -> return@setOnMenuItemClickListener false
            }
            true
        }
        popup.menu.findItem(R.id.action_debug)?.subMenu
            ?.findItem(R.id.action_lens_live_test)?.isVisible = BuildConfig.DEBUG
        popup.show()
    }

    private fun showBlockMenu(block: TranslatedBlock, anchor: View) {
        val popup = PopupMenu(this, anchor)
        popup.menuInflater.inflate(R.menu.menu_block, popup.menu)
        val language = viewModel.state.value?.language ?: Language.RU
        val actions = blockMenuActions(block, language)
        val hasTranslation = BlockMenuAction.DELETE in actions
        val showTransliteration = BlockMenuAction.TRANSLITERATE in actions
        val transliterateItem = popup.menu.findItem(R.id.action_transliterate_block)
        transliterateItem.isVisible = showTransliteration
        transliterateItem.title = getString(
            if (viewModel.state.value?.transliteratedIds?.contains(block.id) == true) {
                R.string.show_translation
            } else {
                R.string.transliterate_block
            },
        )
        popup.menu.findItem(R.id.action_delete_block).isVisible = hasTranslation
        popup.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                R.id.action_edit_block -> showEditDialog(block)
                R.id.action_copy_block ->
                    copyText(block.translation.ifBlank { block.originalText })
                R.id.action_transliterate_block ->
                    viewModel.toggleBlockTransliteration(block.id)
                R.id.action_delete_block -> viewModel.deleteBlock(block.id)
                else -> return@setOnMenuItemClickListener false
            }
            true
        }
        popup.show()
    }

    private fun launchModelPicker() {
        if (viewModel.state.value?.installingModel == true) {
            AppLog.i("PACK", "launchModelPicker ignored: install in progress")
            return
        }
        AppLog.i("PACK", "launchModelPicker")
        Toast.makeText(this, R.string.install_model_hint, Toast.LENGTH_LONG).show()
        installModelPack.launch(
            arrayOf(
                "application/zip",
                "application/x-zip-compressed",
                "application/octet-stream",
            ),
        )
    }

    private fun showSettings() {
        SettingsDialog.show(
            context = this,
            normalizerStatus = viewModel.normalizerStatus,
            translatorStatus = viewModel.translatorStatus,
            onChanged = { adapter.notifyDataSetChanged() },
            beamOverride = viewModel.debugBeamOverride(),
            hybridMinWords = viewModel.hybridMinWords(),
            hybridConfidence = viewModel.hybridConfidenceThreshold(),
            onBeamSelected = { viewModel.setDebugBeamOverride(it) },
            onHybridChanged = { minWords, confidence ->
                viewModel.setHybridMinWords(minWords)
                viewModel.setHybridConfidenceThreshold(confidence)
            },
            onInstallModel = { launchModelPicker() },
            uiLanguage = uiLanguageStore.load(),
            onUiLanguageSelected = { selectUiLanguage(it) },
            diagnosticsOcr = viewModel.state.value?.ocrEngine
                ?: getString(R.string.diagnostics_ocr_default),
            diagnosticsTranslator = viewModel.currentTranslatorName()
                ?: getString(R.string.diagnostics_not_loaded),
        )
    }

    private fun applySavedUiLanguageIfNeeded() {
        val saved = uiLanguageStore.load()
        val current = AppCompatDelegate.getApplicationLocales()
        val currentLanguage = current.toLanguageTags()
            .substringBefore(',')
            .substringBefore('-')
            .lowercase()
        if (current.isEmpty || currentLanguage != saved.tag) {
            AppCompatDelegate.setApplicationLocales(
                LocaleListCompat.forLanguageTags(saved.tag),
            )
        }
    }

    private fun selectUiLanguage(language: UiLanguage) {
        if (uiLanguageStore.load() == language) return
        uiLanguageStore.save(language)
        AppCompatDelegate.setApplicationLocales(
            LocaleListCompat.forLanguageTags(language.tag),
        )
        // AppCompat recreates this Activity automatically.
        // Do not call recreate(), finish(), startActivity(), or restart the process.
    }

    private fun showAbout() {
        val message = formatAboutMessage(
            versionLine = getString(R.string.about_version, BuildConfig.VERSION_NAME),
            body = getString(R.string.about_message),
        )
        AlertDialog.Builder(this)
            .setTitle(R.string.about_title)
            .setMessage(message)
            .setNeutralButton(R.string.about_licenses) { _, _ -> showLicenses() }
            .setPositiveButton(android.R.string.ok, null)
            .show()
    }

    private fun showLicenses() {
        val text = runCatching { readLicenseAssets() }
            .getOrElse { getString(R.string.about_licenses_error) }
        val padding = (16 * resources.displayMetrics.density).toInt()
        val body = TextView(this).apply {
            setText(text)
            setTextSize(12f)
            setPadding(padding, padding, padding, padding)
        }
        val scroll = ScrollView(this).apply { addView(body) }
        AlertDialog.Builder(this)
            .setTitle(R.string.about_licenses)
            .setView(scroll)
            .setPositiveButton(android.R.string.ok, null)
            .show()
    }

    private fun readLicenseAssets(): String {
        val files = listOf(
            "THIRD_PARTY_NOTICES.md",
            "NOTICE.txt",
            "LICENSE-APACHE-2.0.txt",
            "LICENSE-MIT.txt",
            "LICENSE-CC-BY-NC-4.0.txt",
            "LICENSE-CC-BY-SA-4.0.txt",
            "LICENSE-LLVM-EXCEPTION.txt",
        )
        return files.joinToString("\n\n") { name ->
            assets.open("licenses/$name").bufferedReader().use { it.readText() }.trim()
        }
    }

    private fun sendLog() {
        val file = File(filesDir, "logs/nkarlens.log")
        if (!file.exists()) {
            AppLog.i("LOG", "send requested, no log file")
            Toast.makeText(this, R.string.send_log_missing, Toast.LENGTH_SHORT).show()
            return
        }
        val uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        startActivity(Intent.createChooser(intent, getString(R.string.send_log_title)))
    }

    private fun speakBlock(block: TranslatedBlock) {
        if (speakingBlockId == block.id) {
            ttsController.stop()
            return
        }
        if (speakingBlockId != null || ttsController.state.value is TtsState.Speaking) {
            ttsController.stop()
            speakingBlockId = null
            adapter.setSpeakingBlock(null)
        }
        if (ttsController.state.value is TtsState.MissingVoice) {
            showTtsProblem()
            return
        }
        lifecycleScope.launch {
            val current = ttsController.state.value
            if (current is TtsState.Initializing || current is TtsState.Error) {
                ttsController.refresh()
            }
            if (ttsController.state.value !is TtsState.Ready) {
                showTtsProblem()
                return@launch
            }
            speakingBlockId = block.id
            adapter.setSpeakingBlock(block.id)
            ttsController.speak(block.originalText)
            showTtsProblem()
        }
    }

    private fun speakOriginal(text: String) {
        if (ttsController.state.value is TtsState.MissingVoice) {
            showTtsProblem()
            return
        }
        lifecycleScope.launch {
            val current = ttsController.state.value
            if (current is TtsState.Initializing || current is TtsState.Error) {
                ttsController.refresh()
            }
            if (ttsController.state.value !is TtsState.Ready) {
                showTtsProblem()
                return@launch
            }
            ttsController.speak(text)
            showTtsProblem()
        }
    }

    private fun showTtsProblem() {
        when (val state = ttsController.state.value) {
            is TtsState.MissingVoice -> binding.mainMessageBar.show(
                getString(R.string.tts_missing_voice_short),
                getString(R.string.tts_configure),
            ) { openTtsSettings() }
            is TtsState.Error -> binding.mainMessageBar.show(
                getString(R.string.tts_error_format, state.message),
                getString(R.string.tts_configure),
            ) { openTtsSettings() }
            else -> Unit
        }
    }

    private fun openTtsSettings() {
        val intent = Intent("com.android.settings.TTS_SETTINGS")
        try {
            startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }
    }

    private fun render(state: dev.nkarlens.domain.UiState) {
        val statusRow = MainStatusRow.of(
            MainStatusRow.Input(
                busy = state.busy,
                selectivePass = state.selectivePass,
                translatingIds = state.translatingIds,
                accurateBlockId = state.accurateBlockId,
                blockCount = state.blocks.size,
                error = state.error,
                hasImage = state.image != null,
                noText = state.status?.resId == R.string.status_no_text,
            )
        )
        binding.status.text = when (val text = statusRow.text) {
            is MainStatusText.FullPass ->
                MainStatus.translating(text.done, text.total, mainScreenCopy)
            MainStatusText.PerCard -> MainStatus.translating(0, 0, mainScreenCopy)
            is MainStatusText.Done -> MainStatus.done(text.blockCount, mainScreenCopy)
            MainStatusText.FromState -> state.status?.format(this) ?: ""
        }
        binding.statusDot.visibility = if (statusRow.done) View.VISIBLE else View.GONE
        binding.progress.visibility = if (state.busy) View.VISIBLE else View.GONE
        binding.statusRetry.visibility = if (statusRow.retryVisible) View.VISIBLE else View.GONE
        val canOpenAlign = AlignmentUiRules.canOpenAlign(
            state.image != null,
            state.alignmentReady,
            state.lensActive,
            state.editActive,
            state.alignment.active,
        )
        binding.alignPhoto.isEnabled = canOpenAlign
        binding.alignPhoto.alpha = if (canOpenAlign) 1f else 0.38f
        binding.resetAlign.visibility =
            if (state.alignment.applied && !state.lensActive && !state.editActive &&
                !state.alignment.active) View.VISIBLE else View.GONE
        val canReset = AlignmentUiRules.canResetAlignment(
            state.alignment.applied, state.lensActive, state.editActive,
            state.alignment.active, state.alignment.busy,
        )
        binding.resetAlign.isEnabled = canReset
        binding.resetAlign.alpha = if (canReset) 1f else 0.38f
        val canEdit = EditUiRules.canOpenFrames(
            state.image != null,
            state.alignmentReady,
            state.lensActive,
            state.alignment.active,
            state.alignment.busy,
            state.busy,
            state.translatingIds.isNotEmpty(),
        )
        binding.editFrames.isEnabled = canEdit
        binding.editFrames.alpha = if (canEdit) 1f else 0.38f
        val canChoosePhoto = AlignmentUiRules.canChooseNewPhoto(
            state.lensActive, state.editActive, state.alignment.active, state.alignment.busy,
        )
        binding.takePhoto.isEnabled = canChoosePhoto
        binding.takePhoto.alpha = if (canChoosePhoto) 1f else 0.38f
        binding.pickGallery.isEnabled = canChoosePhoto
        binding.pickGallery.alpha = if (canChoosePhoto) 1f else 0.38f

        val empty = state.image == null
        binding.emptyPhotoCard.visibility = if (empty) View.VISIBLE else View.GONE
        binding.photoFrame.visibility = if (empty) View.GONE else View.VISIBLE
        binding.actionRow.visibility = View.VISIBLE
        binding.statusRow.visibility =
            if (empty && !state.modelsLoading && !state.busy) View.GONE else View.VISIBLE
        binding.footer.visibility = if (state.blocks.isNotEmpty()) View.VISIBLE else View.GONE

        val tech = TechLine.format(state.ocrMs, state.translateMs, mainScreenCopy)
        binding.techLine.text = tech
        binding.techLine.visibility = if (tech.isBlank()) View.GONE else View.VISIBLE
        val canShare = state.blocks.isNotEmpty() && !state.busy
        binding.copyAll.isEnabled = canShare
        binding.copyAll.alpha = if (canShare) 1f else 0.38f
        binding.shareAll.isEnabled = canShare
        binding.shareAll.alpha = if (canShare) 1f else 0.38f

        binding.modelMissingCard.visibility =
            if (!state.translationAvailable && !state.modelsLoading) View.VISIBLE else View.GONE
        binding.modelMissingInstall.isEnabled = state.installModelEnabled
        binding.modelMissingInstall.alpha = if (state.installModelEnabled) 1f else 0.5f
        binding.modelMissingCard.isEnabled = state.installModelEnabled
        binding.modelMissingCard.alpha = if (state.installModelEnabled) 1f else 0.6f

        binding.photoBox.setContent(
            image = state.image,
            boxes = state.blocks.map { it.id to it.bbox },
            selectedId = state.blocks.firstOrNull { it.isSelected }?.id,
        )
        binding.overlayView.setTransliterationTarget(state.language.transliterationTarget())
        binding.overlayView.setTransliterationEnabled(state.language.supportsTransliteration)
        adapter.translatingIds = state.translatingIds
        adapter.accurateBlockId = state.accurateBlockId
        adapter.transliteratedIds =
            if (state.language.supportsTransliteration) state.transliteratedIds else emptySet()
        adapter.translationTarget = state.language.transliterationTarget()
        // Final review I2: номер едет в элементе — DiffUtil перерисовывает
        // карточки, у которых сдвинулась позиция.
        adapter.submitList(
            state.blocks.mapIndexed { index, block ->
                NumberedBlock(index + 1, block)
            }
        )
        renderAppBar(state)

        val alignment = state.alignment
        if (alignment.active) {
            if (!wasAlignActive) {
                binding.alignView.resetView()
                wasAlignActive = true
            }
            binding.alignView.setContent(viewModel.alignmentBitmap(), alignment.quad)
        } else {
            wasAlignActive = false
        }
        binding.alignApply.isEnabled = alignment.active && alignment.valid && !alignment.busy
        binding.alignApply.alpha = if (binding.alignApply.isEnabled) 1f else 0.38f
        binding.alignReset.visibility =
            if (alignment.active && alignment.applied) View.VISIBLE else View.GONE
        binding.alignHint.text = when {
            !alignment.valid -> getString(R.string.align_invalid)
            alignment.suggesting -> getString(R.string.align_suggesting)
            alignment.autoSuggested -> getString(R.string.align_auto_hint)
            else -> getString(R.string.align_hint)
        }
        editBackCallback.isEnabled = state.editActive
        alignBackCallback.isEnabled = alignment.active
        syncViewVisibility()
    }

    private fun retryLastAction() {
        if (viewModel.state.value?.blocks?.isNotEmpty() == true) {
            viewModel.retryTranslation()
        } else {
            lastImageUri?.let(viewModel::analyze)
        }
    }

    private fun buildMainScreenCopy(): MainScreenCopy {
        val locale = resources.configuration.locales[0]
        val blockWords = mapOf(
            PluralCategory.ONE to getString(R.string.block_count_one),
            PluralCategory.FEW to getString(R.string.block_count_few),
            PluralCategory.MANY to getString(R.string.block_count_many),
            PluralCategory.OTHER to getString(R.string.block_count_other),
        )
        return MainScreenCopy(
            techOcrFormat = getString(R.string.tech_ocr_format),
            techTranslateFormat = getString(R.string.tech_translate_format),
            done = getString(R.string.status_done),
            doneFormat = getString(R.string.status_done_format),
            translating = getString(R.string.status_translate),
            translatingFormat = getString(R.string.status_translating_format),
            blockWord = { n ->
                blockWords.getValue(PluralRules.forLanguage(locale.language, n))
            },
            decimalSeparator = DecimalFormatSymbols.getInstance(locale).decimalSeparator,
        )
    }

    private fun renderAppBar(state: dev.nkarlens.domain.UiState) {
        val p = AppBarPresentationRules.of(state.lensActive)
        val dark = p.mode == AppMode.LENS
        val text = ContextCompat.getColor(this, R.color.nkarlens_text)
        val muted = ContextCompat.getColor(this, R.color.nkarlens_muted)
        val white = ContextCompat.getColor(this, android.R.color.white)
        val unselected = if (dark) white else muted

        binding.languageSwitch.visibility = if (p.showLanguageSegments) View.VISIBLE else View.GONE
        binding.menuButton.visibility =
            if (p.showOverflow) View.VISIBLE else View.INVISIBLE
        ImageViewCompat.setImageTintList(
            binding.menuButton,
            ColorStateList.valueOf(if (dark) white else text),
        )

        binding.appBar.setBackgroundResource(
            if (dark) R.drawable.bg_lens_top_scrim else R.drawable.bg_app_bar,
        )
        binding.appTitle.setTextColor(if (dark) white else text)
        binding.modeSwitch.setBackgroundResource(
            if (dark) R.drawable.bg_segment_track_dark else R.drawable.bg_segment_track_light,
        )
        binding.languageSegments.setBackgroundResource(
            if (dark) {
                R.drawable.bg_segment_track_compact_dark
            } else {
                R.drawable.bg_segment_track_compact_light
            },
        )
        setSegment(binding.modeFull, p.mode == AppMode.FULL, white, unselected)
        setSegment(binding.modeLens, p.mode == AppMode.LENS, white, unselected)
        setSegment(
            binding.languageRu,
            state.language == Language.RU,
            white,
            unselected,
            R.drawable.bg_segment_thumb_compact,
        )
        setSegment(
            binding.languageEn,
            state.language == Language.EN,
            white,
            unselected,
            R.drawable.bg_segment_thumb_compact,
        )
    }

    private fun setSegment(
        view: android.widget.TextView,
        selected: Boolean,
        selectedColor: Int,
        unselectedColor: Int,
        thumb: Int = R.drawable.bg_segment_thumb,
    ) {
        val color = if (selected) selectedColor else unselectedColor
        view.isSelected = selected
        view.setBackgroundResource(
            if (selected) thumb else android.R.color.transparent,
        )
        view.setTextColor(color)
        TextViewCompat.setCompoundDrawableTintList(view, ColorStateList.valueOf(color))
    }

    private fun levelPriority(level: AppLog.Level): Int = when (level) {
        AppLog.Level.DEBUG -> android.util.Log.DEBUG
        AppLog.Level.INFO -> android.util.Log.INFO
        AppLog.Level.WARN -> android.util.Log.WARN
        AppLog.Level.ERROR -> android.util.Log.ERROR
    }

    private fun openPhotoViewer(selectedId: Int? = null) {
        val state = viewModel.state.value ?: return
        val image = state.image ?: return
        val boxes = state.blocks.map { it.id to it.bbox }
        PhotoViewerDialog.show(this, image, boxes, selectedId) { id ->
            if (id != null) {
                val index = state.blocks.indexOfFirst { it.id == id }
                if (index >= 0) {
                    viewModel.selectBlock(id)
                    binding.blocksList.scrollToPosition(index)
                }
            }
        }
    }

    private fun openCamera() {
        if (!hasCameraPermission()) {
            requestCameraAccess()
            return
        }
        try {
            val dir = getExternalFilesDir(android.os.Environment.DIRECTORY_PICTURES)
                ?: File(filesDir, "images")
            if (!dir.isDirectory) dir.mkdirs()
            val file = File.createTempFile("nkarlens_", ".jpg", dir)
            val uri = FileProvider.getUriForFile(
                this,
                "$packageName.fileprovider",
                file,
            )
            cameraUri = uri
            AppLog.i("CAM", "launch photo capture")
            takePicture.launch(uri)
        } catch (e: Exception) {
            AppLog.e("CAM", "open camera failed", e)
            Toast.makeText(this, R.string.camera_error, Toast.LENGTH_SHORT).show()
        }
    }

    private fun showEditDialog(block: TranslatedBlock) {
        val input = EditText(this).apply {
            setText(block.originalText)
            setSelection(text.length)
            minLines = 3
            maxLines = 8
            inputType = android.text.InputType.TYPE_CLASS_TEXT or
                android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE
            hint = getString(R.string.edit_block_hint)
        }
        val density = resources.displayMetrics.density
        val container = FrameLayout(this).apply {
            setPadding(
                (24 * density).toInt(),
                (8 * density).toInt(),
                (24 * density).toInt(),
                0,
            )
            addView(
                input,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                ),
            )
        }
        AlertDialog.Builder(this)
            .setTitle(R.string.edit_block_title)
            .setView(container)
            .setPositiveButton(R.string.retranslate) { _, _ ->
                viewModel.updateBlockText(block.id, input.text.toString())
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun copyText(text: String) {
        if (text.isBlank()) return
        val clipboard = getSystemService(ClipboardManager::class.java)
        clipboard.setPrimaryClip(ClipData.newPlainText(getString(R.string.app_name), text))
        Toast.makeText(this, R.string.copied, Toast.LENGTH_SHORT).show()
    }

    private fun shareText(text: String) {
        if (text.isBlank()) return
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
        }
        startActivity(Intent.createChooser(intent, getString(R.string.share_chooser)))
    }

    override fun onResume() {
        super.onResume()
        if (::ttsController.isInitialized) {
            val tts = ttsController.state.value
            if (tts is TtsState.MissingVoice || tts is TtsState.Error) {
                lifecycleScope.launch { ttsController.refresh() }
            }
        }
        if (viewModel.state.value?.lensActive == true) {
            if (!hasCameraPermission()) {
                showLensPermissionError()
                return
            }
            startCameraOrShowError("resume")
        }
    }

    override fun onPause() {
        super.onPause()
        stopCamera()
    }

    override fun onDestroy() {
        if (debugReceiverRegistered) {
            runCatching { unregisterReceiver(debugAnalyzeReceiver) }
            debugReceiverRegistered = false
        }
        if (::ttsController.isInitialized) ttsController.release()
        if (::binding.isInitialized) releaseFrozenFrame()
        stopCamera()
        super.onDestroy()
    }

    private fun stopCamera() {
        try { cameraProvider?.unbindAll() } catch (_: Exception) {}
        camera = null
        frameAnalyzer = null
        imageCapture = null
        cameraProvider = null
        cameraExecutor?.shutdown()
        cameraExecutor = null
        torchOn = false
        if (::binding.isInitialized) {
            updateTorchUi(enabled = false, on = false)
        }
    }

    private var cameraExecutor: java.util.concurrent.ExecutorService? = null
    private var cameraProvider: androidx.camera.lifecycle.ProcessCameraProvider? = null
    private var camera: androidx.camera.core.Camera? = null
    private var frameAnalyzer: dev.nkarlens.lens.FrameAnalyzer? = null
    private var imageCapture: androidx.camera.core.ImageCapture? = null
    private var torchOn = false
    private var captureRequestedAt = 0L

    private fun toggleTorch() {
        val cam = camera ?: return
        if (!cam.cameraInfo.hasFlashUnit()) {
            updateTorchUi(enabled = false, on = false)
            return
        }
        torchOn = !torchOn
        cam.cameraControl.enableTorch(torchOn)
        updateTorchUi(enabled = true, on = torchOn)
    }

    private fun updateTorchUi(enabled: Boolean, on: Boolean) {
        // INVISIBLE, not GONE: lensTorch is the left weighted spacer that keeps
        // the wrap-content shutter centred when the camera has no flash unit.
        binding.lensTorch.visibility = if (enabled) View.VISIBLE else View.INVISIBLE
        binding.lensTorchIcon.isEnabled = enabled
        binding.lensTorchIcon.setImageResource(
            if (on) R.drawable.ic_flash_on else R.drawable.ic_flash_off,
        )
        val tint = ContextCompat.getColor(
            this,
            if (on) R.color.nkarlens_blue_light else android.R.color.white,
        )
        ImageViewCompat.setImageTintList(
            binding.lensTorchIcon,
            ColorStateList.valueOf(tint),
        )
        binding.lensTorchIcon.contentDescription = getString(
            if (on) R.string.lens_torch_on else R.string.lens_torch_off,
        )
    }

    private fun updateLensControls() {
        if (lensFrozen) {
            binding.lensShutterLabel.setText(R.string.lens_shutter_again)
            binding.lensShutter.setImageResource(R.drawable.ic_refresh)
            ImageViewCompat.setImageTintList(
                binding.lensShutter,
                ColorStateList.valueOf(
                    ContextCompat.getColor(this, R.color.nkarlens_lens_status),
                ),
            )
            binding.lensShutter.contentDescription = getString(R.string.lens_shutter_again)
        } else {
            binding.lensShutterLabel.setText(R.string.lens_shutter)
            binding.lensShutter.setImageDrawable(null)
            ImageViewCompat.setImageTintList(binding.lensShutter, null)
            binding.lensShutter.contentDescription = getString(R.string.lens_shutter)
        }
        val state = viewModel.lensState.value
        binding.lensShutter.isEnabled = state.shutterEnabled(lensFrozen)
        updateTorchUi(
            enabled = camera?.cameraInfo?.hasFlashUnit() == true,
            on = torchOn,
        )
    }

    private fun captureNow() {
        if (lensFrozen) {
            resumeLivePreview()
            return
        }
        if (!hasCameraPermission()) {
            showLensPermissionError()
            return
        }
        val closed = camera?.cameraInfo?.cameraState?.value?.type ==
            androidx.camera.core.CameraState.Type.CLOSED
        if (camera == null || cameraProvider == null || closed) {
            startCameraOrShowError("capture")
        }
        captureRequestedAt = System.currentTimeMillis()
        // Freeze the preview at the tap, not after ImageCapture's JPEG round-trip.
        // PreviewView.bitmap is the last rendered frame (≈16–100 ms old) and is
        // good enough for OCR; ImageCapture remains a fallback for null snapshots.
        val snapshot = binding.previewView.bitmap
        if (snapshot != null) {
            AppLog.i(
                "CAM",
                "lens snapshot ${snapshot.width}x${snapshot.height} " +
                    "at=${System.currentTimeMillis() - captureRequestedAt}ms",
            )
            onLensCaptured(snapshot)
            return
        }
        val capture = imageCapture
        if (capture == null) {
            // Fallback for cameras where ImageCapture could not be bound.
            frameAnalyzer?.requestCapture()
            return
        }
        binding.lensStatus.visibility = View.GONE
        val dir = getExternalFilesDir(android.os.Environment.DIRECTORY_PICTURES)
            ?: File(filesDir, "images").also { it.mkdirs() }
        val file = File.createTempFile("nkarlens_lens_", ".jpg", dir)
        val output = androidx.camera.core.ImageCapture.OutputFileOptions.Builder(file).build()
        val executor = cameraExecutor ?: run {
            file.delete()
            return
        }
        capture.takePicture(
            output,
            executor,
            object : androidx.camera.core.ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(
                    outputFileResults: androidx.camera.core.ImageCapture.OutputFileResults,
                ) {
                    val bitmap = runCatching {
                        BitmapLoader(contentResolver).load(Uri.fromFile(file), 4096)
                    }.getOrNull()
                    file.delete()
                    if (bitmap == null) {
                        runOnUiThread {
                            Toast.makeText(
                                this@MainActivity,
                                R.string.camera_error,
                                Toast.LENGTH_SHORT,
                            ).show()
                        }
                        return
                    }
                    onLensCaptured(bitmap)
                }

                override fun onError(
                    exception: androidx.camera.core.ImageCaptureException,
                ) {
                    file.delete()
                    AppLog.e("CAM", "lens capture failed", exception)
                    runOnUiThread {
                        showLensError(
                            messageRes = R.string.lens_camera_error,
                            primaryTextRes = R.string.lens_retry,
                            primaryAction = { startCameraOrShowError("retry") },
                            secondaryTextRes = R.string.lens_open_settings,
                            secondaryAction = { openAppSettings() },
                        )
                    }
                }
            },
        )
    }

    private fun startCamera() {
        val executor = java.util.concurrent.Executors.newSingleThreadExecutor()
        cameraExecutor?.shutdown()
        cameraExecutor = executor
        try {
            val cameraProvider = androidx.camera.lifecycle.ProcessCameraProvider.getInstance(this).get()
            this.cameraProvider = cameraProvider
            val resolutionSelector = androidx.camera.core.resolutionselector.ResolutionSelector.Builder()
                .setResolutionStrategy(
                    androidx.camera.core.resolutionselector.ResolutionStrategy(
                        android.util.Size(1280, 720),
                        androidx.camera.core.resolutionselector.ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER,
                    ),
                )
                .build()
            val preview = androidx.camera.core.Preview.Builder()
                .setResolutionSelector(resolutionSelector)
                .setTargetRotation(windowManager.defaultDisplay.rotation)
                .build().also {
                it.surfaceProvider = binding.previewView.surfaceProvider
            }
            binding.previewView.scaleType = androidx.camera.view.PreviewView.ScaleType.FILL_CENTER
            val imageAnalysis = androidx.camera.core.ImageAnalysis.Builder()
                .setResolutionSelector(resolutionSelector)
                .setBackpressureStrategy(androidx.camera.core.ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .setTargetRotation(windowManager.defaultDisplay.rotation)
                .build()
            val imageCapture = androidx.camera.core.ImageCapture.Builder()
                .setCaptureMode(androidx.camera.core.ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                .setTargetRotation(windowManager.defaultDisplay.rotation)
                .build()
            val analyzer = dev.nkarlens.lens.FrameAnalyzer(
                onFrame = { bitmap ->
                    if (lensFrozen) {
                        bitmap.recycle()
                        false
                    } else {
                        viewModel.processLensFrame(
                            bitmap,
                            ::onLensProgress,
                            ::onLensResult,
                            ::onLensOcrStarted,
                        )
                    }
                },
                onCapture = { bitmap -> onLensCaptured(bitmap) },
                hasText = { viewModel.lensState.value.items.isNotEmpty() },
                sharpnessGate = StartupSharpnessGate(
                    threshold = effectiveSharpnessThreshold(),
                ),
                onBlurrySkip = { lensLiveTest?.blurrySkipped(it) },
            )
            frameAnalyzer = analyzer
            this.imageCapture = imageCapture
            imageAnalysis.setAnalyzer(executor, analyzer)
            val cameraSelector = androidx.camera.core.CameraSelector.DEFAULT_BACK_CAMERA
            cameraProvider.unbindAll()
            val bound = cameraProvider.bindToLifecycle(
                this,
                cameraSelector,
                preview,
                imageAnalysis,
                imageCapture,
            )
            camera = bound
            lensLiveTest?.cameraBound()
            viewModel.lensCameraReady()
            torchOn = false
            updateLensControls()
        } catch (e: Exception) {
            executor.shutdown()
            cameraExecutor = null
            camera = null
            frameAnalyzer = null
            imageCapture = null
            cameraProvider = null
            throw e
        }
    }

    private fun startCameraOrShowError(source: String) {
        // Permission grant callback starts the camera and the onResume that
        // follows would rebind it a second time; skip when already bound.
        // A failed startCamera() nulls cameraProvider, so retry still passes.
        if (cameraProvider != null) return
        hideLensError()
        binding.lensStatus.setText(R.string.lens_starting)
        binding.lensStatus.visibility = View.VISIBLE
        try {
            startCamera()
        } catch (e: Exception) {
            AppLog.w("CAM", "lens error: $source ${e.message ?: ""}")
            updateTorchUi(enabled = false, on = false)
            showLensError(
                messageRes = R.string.lens_camera_error,
                primaryTextRes = R.string.lens_retry,
                primaryAction = { startCameraOrShowError("retry") },
                secondaryTextRes = R.string.lens_open_settings,
                secondaryAction = { openAppSettings() },
            )
        }
    }

    private fun onLensCaptured(bitmap: Bitmap) {
        if (viewModel.state.value?.lensActive != true) {
            bitmap.recycle()
            return
        }
        if (captureRequestedAt > 0L) {
            AppLog.i(
                "CAM",
                "lens freeze ${System.currentTimeMillis() - captureRequestedAt}ms " +
                    "${bitmap.width}x${bitmap.height}",
            )
            captureRequestedAt = 0L
        }
        lensFrozen = true
        val frozen = bitmap.copy(Bitmap.Config.ARGB_8888, false)
        viewModel.clearLensOverlay()
        viewModel.processCapturedFrame(bitmap)
        runOnUiThread {
            if (frozen == null) {
                lensFrozen = false
                updateLensControls()
                return@runOnUiThread
            }
            if (!lensFrozen || viewModel.state.value?.lensActive != true) {
                frozen.recycle()
                return@runOnUiThread
            }
            val previous = frozenBitmap
            frozenBitmap = frozen
            binding.lensFrozenImage.setImageBitmap(frozen)
            binding.lensFrozenImage.visibility = View.VISIBLE
            previous?.recycle()
            updateLensControls()
        }
    }

    private fun resumeLivePreview() {
        viewModel.cancelLensCapture()
        releaseFrozenFrame()
        updateLensControls()
    }

    private fun releaseFrozenFrame() {
        lensFrozen = false
        binding.lensFrozenImage.setImageDrawable(null)
        binding.lensFrozenImage.visibility = View.GONE
        frozenBitmap?.recycle()
        frozenBitmap = null
    }

    private fun enterLens() {
        viewModel.setLensMode(true)
        lensLiveTest?.lensEntered()
        syncViewVisibility()
        hideLensError()
        if (!hasCameraPermission()) {
            showLensPermissionError()
            requestCameraAccess()
            return
        }
        startCameraOrShowError("enter")
    }

    private fun exitLens() {
        viewModel.setLensMode(false)
        hideLensError()
        binding.lensStatus.visibility = View.GONE
        releaseFrozenFrame()
        viewModel.clearLensOverlay()
        stopCamera()
        syncViewVisibility()
    }

    private fun showEditBackDialog() {
        AlertDialog.Builder(this)
            .setTitle(R.string.edit_back_title)
            .setMessage(R.string.edit_back_message)
            .setPositiveButton(R.string.edit_back_exit) { _, _ -> viewModel.exitEdit(false) }
            .setNegativeButton(R.string.edit_back_stay, null)
            .show()
    }

    private fun syncViewVisibility() {
        val state = viewModel.state.value
        val lensActive = state?.lensActive == true
        val editActive = state?.editActive == true
        val alignActive = state?.alignment?.active == true
        lensBackCallback.isEnabled = lensActive && !editActive && !alignActive

        // Lens runs on a dark status bar with light icons; Full/edit on white
        // with dark icons (the theme default).
        window.statusBarColor = ContextCompat.getColor(
            this,
            if (lensActive) R.color.nkarlens_lens_status else android.R.color.white,
        )
        WindowInsetsControllerCompat(window, binding.root).isAppearanceLightStatusBars = !lensActive

        when {
            alignActive -> {
                binding.listRoot.visibility = View.GONE
                binding.lensContainer.visibility = View.GONE
                binding.editContainer.visibility = View.GONE
                binding.alignContainer.visibility = View.VISIBLE
                binding.appBar.visibility = View.GONE
            }
            editActive -> {
                // v1.4 edit mode: the fullscreen frame editor owns the window,
                // so the shared app bar is hidden too.
                binding.listRoot.visibility = View.GONE
                binding.lensContainer.visibility = View.GONE
                binding.alignContainer.visibility = View.GONE
                binding.editContainer.visibility = View.VISIBLE
                binding.appBar.visibility = View.GONE
            }
            lensActive -> {
                binding.listRoot.visibility = View.GONE
                binding.lensContainer.visibility = View.VISIBLE
                binding.alignContainer.visibility = View.GONE
                binding.editContainer.visibility = View.GONE
                binding.appBar.visibility = View.VISIBLE
            }
            else -> {
                binding.listRoot.visibility = View.VISIBLE
                binding.lensContainer.visibility = View.GONE
                binding.alignContainer.visibility = View.GONE
                binding.editContainer.visibility = View.GONE
                binding.appBar.visibility = View.VISIBLE
            }
        }
    }

    private fun hasCameraPermission(): Boolean =
        ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.CAMERA,
        ) == PackageManager.PERMISSION_GRANTED

    private fun requestCameraAccess() {
        cameraPermissionRequested = true
        requestCameraPermission.launch(Manifest.permission.CAMERA)
    }

    private fun canAskCameraPermission(): Boolean =
        shouldShowRequestPermissionRationale(Manifest.permission.CAMERA) ||
            !cameraPermissionRequested

    private fun showCameraPermissionDialog() {
        AlertDialog.Builder(this)
            .setMessage(R.string.camera_permission_denied)
            .setPositiveButton(R.string.lens_open_settings) { _, _ -> openAppSettings() }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun showLensPermissionError() {
        if (canAskCameraPermission()) {
            showLensError(
                messageRes = R.string.lens_permission_denied,
                primaryTextRes = R.string.lens_allow,
                primaryAction = { requestCameraAccess() },
                secondaryTextRes = R.string.lens_open_settings,
                secondaryAction = { openAppSettings() },
            )
        } else {
            showLensError(
                messageRes = R.string.lens_permission_denied,
                primaryTextRes = R.string.lens_open_settings,
                primaryAction = { openAppSettings() },
            )
        }
    }

    private fun showLensError(
        messageRes: Int,
        primaryTextRes: Int,
        primaryAction: () -> Unit,
        secondaryTextRes: Int? = null,
        secondaryAction: (() -> Unit)? = null,
    ) {
        binding.lensErrorText.setText(messageRes)
        binding.lensErrorPrimary.setText(primaryTextRes)
        binding.lensErrorPrimary.setOnClickListener { primaryAction() }
        if (secondaryTextRes != null && secondaryAction != null) {
            binding.lensErrorSecondary.setText(secondaryTextRes)
            binding.lensErrorSecondary.setOnClickListener { secondaryAction() }
            binding.lensErrorSecondary.visibility = View.VISIBLE
        } else {
            binding.lensErrorSecondary.visibility = View.GONE
            binding.lensErrorSecondary.setOnClickListener(null)
        }
        binding.lensErrorPanel.visibility = View.VISIBLE
        binding.lensStatus.visibility = View.GONE
        binding.lensHint.visibility = View.GONE
        binding.lensControls.visibility = View.GONE
    }

    private fun hideLensError() {
        binding.lensErrorPanel.visibility = View.GONE
        binding.lensHint.visibility = View.VISIBLE
        binding.lensControls.visibility = View.VISIBLE
    }

    private fun openAppSettings() {
        startActivity(
            Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.fromParts("package", packageName, null),
            ),
        )
    }

    private companion object {
        // DEBUG-ONLY: remove with maybeInjectDebugLensImage before release.
        const val DEBUG_LENS_IMAGE = "dev.nkarlens.DEBUG_LENS_IMAGE"
        const val DEBUG_LENS_LIVE = "dev.nkarlens.DEBUG_LENS_LIVE"
        const val DEBUG_LENS_WARMUP = "dev.nkarlens.DEBUG_LENS_WARMUP"
        const val DEBUG_LENS_DET_LONG_SIDE = "dev.nkarlens.DEBUG_LENS_DET_LONG_SIDE"
        const val DEBUG_LENS_SHARPNESS = "dev.nkarlens.DEBUG_LENS_SHARPNESS"
        const val DEBUG_PHOTO_IMAGE = "dev.nkarlens.DEBUG_PHOTO_IMAGE"
        const val DEBUG_PIVOT_TEXT = "dev.nkarlens.DEBUG_PIVOT_TEXT"
        const val DEBUG_PIVOT_FILE = "dev.nkarlens.DEBUG_PIVOT_FILE"
        const val DEBUG_PIVOT_LIMIT = "dev.nkarlens.DEBUG_PIVOT_LIMIT"
        const val DEBUG_ANALYZE_ACTION = "dev.nkarlens.DEBUG_ANALYZE"
        const val DEBUG_OCR_SKIP_TRANSLATE = "dev.nkarlens.DEBUG_OCR_SKIP_TRANSLATE"
        const val DEBUG_OCR_THREADS = "dev.nkarlens.DEBUG_OCR_THREADS"
        const val DEBUG_OCR_INTER_THREADS = "dev.nkarlens.DEBUG_OCR_INTER_THREADS"
        const val DEBUG_OCR_DET_INTRA = "dev.nkarlens.DEBUG_OCR_DET_INTRA"
        const val DEBUG_OCR_REC_INTRA = "dev.nkarlens.DEBUG_OCR_REC_INTRA"
        const val DEBUG_OCR_DET_INTER = "dev.nkarlens.DEBUG_OCR_DET_INTER"
        const val DEBUG_OCR_REC_INTER = "dev.nkarlens.DEBUG_OCR_REC_INTER"
        const val DEBUG_OCR_ARENA = "dev.nkarlens.DEBUG_OCR_ARENA"
        const val DEBUG_OCR_MEM_PATTERN = "dev.nkarlens.DEBUG_OCR_MEM_PATTERN"
        const val DEBUG_OCR_OPT_LEVEL = "dev.nkarlens.DEBUG_OCR_OPT_LEVEL"
        const val DEBUG_OCR_EXEC_MODE = "dev.nkarlens.DEBUG_OCR_EXEC_MODE"
        const val DEBUG_OCR_EP = "dev.nkarlens.DEBUG_OCR_EP"
        const val DEBUG_OCR_NNAPI_FLAGS = "dev.nkarlens.DEBUG_OCR_NNAPI_FLAGS"
        const val DEBUG_OCR_VERBOSE = "dev.nkarlens.DEBUG_OCR_VERBOSE"
        const val DEBUG_PHOTO_DET_LONG_SIDE = "dev.nkarlens.DEBUG_PHOTO_DET_LONG_SIDE"
        const val DEBUG_CAPTURE_DET_LONG_SIDE = "dev.nkarlens.DEBUG_CAPTURE_DET_LONG_SIDE"
    }
}
