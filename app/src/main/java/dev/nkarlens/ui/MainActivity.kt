package dev.nkarlens.ui

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.Toast
import android.text.InputType
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import dev.nkarlens.BuildConfig
import dev.nkarlens.R
import dev.nkarlens.common.AppLog
import dev.nkarlens.common.LogFileStore
import dev.nkarlens.databinding.ActivityMainBinding
import dev.nkarlens.domain.FrameEditSession
import dev.nkarlens.domain.Language
import dev.nkarlens.domain.LensOverlayItem
import dev.nkarlens.domain.TranslatedBlock
import dev.nkarlens.spell.NormalizerPreferences
import dev.nkarlens.tts.SharedPreferencesTtsPreferences
import dev.nkarlens.tts.SystemTtsEngine
import dev.nkarlens.tts.TtsController
import dev.nkarlens.tts.TtsEngineRegistry
import dev.nkarlens.tts.TtsState
import dev.nkarlens.text.ArmenianTransliterator
import java.io.File
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var adapter: BlockAdapter
    private val viewModel: NkarlensViewModel by viewModels()
    private var cameraUri: android.net.Uri? = null
    private lateinit var ttsController: TtsController
    private var selectedBlockText: String? = null
    private var selectedBlockId: Int? = null
    private var latinShown = false
    private var lastBlocks: List<TranslatedBlock> = emptyList()
    private var toggleModeItem: MenuItem? = null
    private lateinit var editBackCallback: OnBackPressedCallback

    private val takePicture = registerForActivityResult(
        ActivityResultContracts.TakePicture(),
    ) { success ->
        if (success) {
            cameraUri?.let(viewModel::analyze)
        }
    }

    private val pickGallery = registerForActivityResult(
        ActivityResultContracts.GetContent(),
    ) { uri ->
        uri?.let(viewModel::analyze)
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
            enterLens()
        } else {
            // A permanent ("don't ask again") denial lands here too and gets the
            // same handling: the menu entry disappears for the rest of the session.
            onLensPermissionDenied()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        setSupportActionBar(binding.toolbar)

        editBackCallback = object : OnBackPressedCallback(false) {
            override fun handleOnBackPressed() { showEditBackDialog() }
        }
        onBackPressedDispatcher.addCallback(this, editBackCallback)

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

        val normalizerPreferences = NormalizerPreferences(
            getSharedPreferences(NormalizerPreferences.FILE, MODE_PRIVATE),
        )
        adapter = BlockAdapter(
            object : BlockAdapter.Callbacks {
                override fun onSelect(id: Int) = viewModel.selectBlock(id)
                override fun onToggle(id: Int) = viewModel.toggleExpanded(id)
                override fun onEdit(block: TranslatedBlock) = showEditDialog(block)
                override fun onCopy(block: TranslatedBlock) =
                    copyText(block.translation.ifBlank { block.originalText })
                override fun onAccurate(block: TranslatedBlock) = viewModel.retranslateAccurate(block.id)
            },
            showCorrectedOriginal = { normalizerPreferences.showCorrectedOriginal },
        )

        binding.blocksList.layoutManager = LinearLayoutManager(this)
        binding.blocksList.adapter = adapter

        if (BuildConfig.DEBUG) {
            binding.status.setOnLongClickListener {
                val items = arrayOf("Debug beam override", "Hybrid settings")
                AlertDialog.Builder(this)
                    .setTitle("Settings")
                    .setItems(items) { _, which ->
                        when (which) {
                            0 -> showDebugBeamDialog()
                            1 -> showHybridSettingsDialog()
                        }
                    }
                    .show()
                true
            }
        }

        binding.photoBox.onBlockTap = { id ->
            viewModel.selectBlock(id)
            if (id != null) scrollToBlock(id)
        }

        binding.editFrames.setOnClickListener { viewModel.setEditMode(true) }

        binding.takePhoto.setOnClickListener { openCamera() }
        binding.pickGallery.setOnClickListener { pickGallery.launch("image/*") }
        binding.installModel.setOnClickListener {
            Toast.makeText(this, R.string.install_model_hint, Toast.LENGTH_LONG).show()
            installModelPack.launch(
                arrayOf(
                    "application/zip",
                    "application/x-zip-compressed",
                    "application/octet-stream",
                ),
            )
        }
        binding.languageRu.contentDescription =
            getString(R.string.language_content_desc) + ": " + getString(R.string.language_ru)
        binding.languageEn.contentDescription =
            getString(R.string.language_content_desc) + ": " + getString(R.string.language_en)
        binding.languageRu.setOnClickListener { viewModel.setLanguage(Language.RU) }
        binding.languageEn.setOnClickListener { viewModel.setLanguage(Language.EN) }

        binding.copyAll.setOnClickListener { copyText(viewModel.buildShareText()) }
        binding.shareAll.setOnClickListener { shareText(viewModel.buildShareText()) }

        binding.lensToggle.setOnClickListener { enterLens() }
        binding.lensExit.setOnClickListener { exitLens() }
        binding.lensTorch.setOnClickListener { toggleTorch() }
        binding.lensShutter.setOnClickListener { captureNow() }

        val prefs = SharedPreferencesTtsPreferences(getSharedPreferences("tts", MODE_PRIVATE))
        val registry = TtsEngineRegistry(listOf(SystemTtsEngine(applicationContext)), prefs)
        ttsController = TtsController(registry)
        lifecycleScope.launch { ttsController.refresh() }

        binding.ttsPlay.setOnClickListener {
            selectedBlockText?.let { text ->
                lifecycleScope.launch { ttsController.speak(text) }
            }
        }
        binding.ttsStop.setOnClickListener { ttsController.stop() }
        binding.ttsRefresh.setOnClickListener { lifecycleScope.launch { ttsController.refresh() } }
        binding.ttsSettings.setOnClickListener { openTtsSettings() }
        binding.ttsLatinToggle.setOnClickListener {
            latinShown = !latinShown
            renderTts(ttsController.state.value)
        }
        binding.ttsVoice.setOnClickListener { showVoiceDialog() }

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                ttsController.state.collect { renderTts(it) }
            }
        }

        binding.overlayView.callbacks = object : OverlayView.Callbacks {
            override fun onBlockTap(item: LensOverlayItem) {
                viewModel.translateLensBlock(item)
            }

            override fun onSpeakBlock(item: LensOverlayItem) {
                speak(item.originalText)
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
                    binding.overlayView.setItems(
                        state.items,
                        state.frameWidth,
                        state.frameHeight,
                        state.rotationHint,
                        state.translatingIds,
                    )
                    // DF3: render the capture-in-progress banner. Error wins over
                    // busy (matches the previous "error takes priority" behaviour).
                    // isCapture gates the banner: the live path also flips busy=true
                    // during every OCR cycle, and that must not show «Стоп-кадр»
                    // (battery feedback: «слишком часто пишется стоп-кадр»).
                    when {
                        state.error != null -> {
                            binding.lensStatus.text = state.error
                            binding.lensStatus.visibility = View.VISIBLE
                        }
                        state.busy && state.isCapture -> {
                            binding.lensStatus.text = getString(R.string.lens_capture_busy)
                            binding.lensStatus.visibility = View.VISIBLE
                        }
                        else -> binding.lensStatus.visibility = View.GONE
                    }
                }
            }
        }

        viewModel.state.observe(this) { render(it) }
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.menu_main, menu)
        toggleModeItem = menu.findItem(R.id.action_toggle_mode)
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        return when (item.itemId) {
            R.id.action_toggle_mode -> {
                val currentlyLens = viewModel.state.value?.lensActive == true
                if (currentlyLens) exitLens() else enterLens()
                true
            }
            R.id.action_settings -> {
                SettingsDialog.show(this) { adapter.notifyDataSetChanged() }
                true
            }
            R.id.action_about -> {
                AlertDialog.Builder(this)
                    .setTitle(R.string.about_title)
                    .setMessage(R.string.about_message)
                    .setPositiveButton(android.R.string.ok, null)
                    .show()
                true
            }
            R.id.action_send_log -> {
                sendLog()
                true
            }
            else -> super.onOptionsItemSelected(item)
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

    private fun renderTts(state: TtsState) {
        val selected = selectedBlockText
        if (selected == null) {
            binding.ttsPanel.visibility = View.GONE
            binding.ttsLatin.visibility = View.GONE
        } else {
            binding.ttsPanel.visibility = View.VISIBLE
            binding.ttsOriginal.text = selected
            binding.ttsLatin.visibility = if (latinShown) View.VISIBLE else View.GONE
            if (latinShown) {
                binding.ttsLatin.text = ArmenianTransliterator.transliterate(selected)
            }
        }

        binding.ttsMissingBanner.visibility = View.GONE
        binding.ttsSettings.isEnabled = true
        val busy = state is TtsState.Speaking || state is TtsState.Initializing
        binding.ttsRefresh.isEnabled = !busy
        binding.ttsVoice.isEnabled = !busy && ttsController.availableVoices().isNotEmpty()
        when (state) {
            TtsState.Initializing -> {
                binding.ttsEngineLabel.text = getString(R.string.tts_initializing)
                binding.ttsPlay.isEnabled = false
                binding.ttsStop.isEnabled = false
            }
            is TtsState.Ready -> {
                binding.ttsEngineLabel.text = getString(
                    R.string.tts_engine_format,
                    state.engineName,
                    state.voiceName,
                )
                binding.ttsPlay.isEnabled = true
                binding.ttsStop.isEnabled = false
            }
            TtsState.Speaking -> {
                binding.ttsEngineLabel.text = getString(R.string.tts_speaking)
                binding.ttsPlay.isEnabled = false
                binding.ttsStop.isEnabled = true
            }
            is TtsState.MissingVoice -> {
                binding.ttsMissingBanner.visibility = View.VISIBLE
                binding.ttsEngineLabel.text = getString(R.string.tts_missing_voice)
                binding.ttsPlay.isEnabled = false
                binding.ttsStop.isEnabled = false
            }
            is TtsState.Error -> {
                binding.ttsEngineLabel.text = getString(R.string.tts_error_format, state.message)
                binding.ttsPlay.isEnabled = true
                binding.ttsStop.isEnabled = false
            }
        }
    }

    private fun showVoiceDialog() {
        // Defensive: the registry already hides non-Armenian voices, and
        // selecting one here would bypass the MissingVoice guarantee.
        val voices = ttsController.availableVoices().filter { it.isArmenian }
        if (voices.isEmpty()) {
            Toast.makeText(this, R.string.tts_no_voices, Toast.LENGTH_SHORT).show()
            return
        }
        val labels = voices.map { voice ->
            getString(
                R.string.tts_voice_item_format,
                voice.engineId,
                voice.name,
                voice.locale.toLanguageTag(),
            )
        }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle(R.string.tts_select_voice)
            .setItems(labels) { _, which -> ttsController.selectVoice(voices[which]) }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun speak(text: String) {
        if (ttsController.state.value is TtsState.MissingVoice) {
            AlertDialog.Builder(this)
                .setMessage(R.string.tts_missing_voice)
                .setPositiveButton(R.string.tts_settings) { _, _ -> openTtsSettings() }
                .setNegativeButton(R.string.cancel, null)
                .show()
            return
        }
        lifecycleScope.launch { ttsController.speak(text) }
    }

    private fun showDebugBeamDialog() {
        val options = arrayOf("Гибрид (0)", "beam 1", "beam 2", "beam 4", "beam 8")
        val values = intArrayOf(0, 1, 2, 4, 8)
        val current = viewModel.debugBeamOverride()
        val checked = values.indexOf(current).coerceAtLeast(0)
        AlertDialog.Builder(this)
            .setTitle("Debug beam override")
            .setSingleChoiceItems(options, checked) { dialog, which ->
                viewModel.setDebugBeamOverride(values[which])
                dialog.dismiss()
            }
            .show()
    }

    private fun showHybridSettingsDialog() {
        val minInput = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_NUMBER
            setText(viewModel.hybridMinWords().toString())
            hint = "min words for beam1"
        }
        val confInput = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_NUMBER
            setText(viewModel.hybridConfidenceThreshold().toString())
            hint = "confidence threshold for beam4"
        }
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 24, 48, 0)
            addView(minInput)
            addView(confInput)
        }
        AlertDialog.Builder(this)
            .setTitle("Hybrid settings")
            .setMessage("min words for beam1 / confidence threshold for beam4")
            .setView(layout)
            .setPositiveButton("OK") { _, _ ->
                minInput.text.toString().toIntOrNull()?.let { viewModel.setHybridMinWords(it) }
                confInput.text.toString().toIntOrNull()?.let { viewModel.setHybridConfidenceThreshold(it) }
            }
            .setNegativeButton("Cancel", null)
            .show()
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
        binding.status.text = state.status
        binding.progress.visibility = if (state.busy) View.VISIBLE else View.GONE
        binding.takePhoto.isEnabled = !state.busy
        binding.pickGallery.isEnabled = !state.busy
        binding.installModel.isEnabled = !state.busy
        binding.lowConfidenceBanner.visibility = if (state.lowConfidence) View.VISIBLE else View.GONE
        binding.copyAll.isEnabled = state.blocks.isNotEmpty() && !state.busy
        binding.shareAll.isEnabled = state.blocks.isNotEmpty() && !state.busy
        binding.photoHint.visibility = if (state.image == null) View.VISIBLE else View.GONE
        // Device round 3: во время перевода кнопка активна (вход прерывает
        // выборочный проход, бланки добьются на «Готово»); во время
        // распознавания — нет.
        binding.editFrames.isEnabled =
            state.blocks.isNotEmpty() && !state.lensActive &&
                (!state.busy || state.status == getString(R.string.status_translate))

        binding.photoBox.setContent(
            image = state.image,
            boxes = state.blocks.map { it.id to it.bbox },
            selectedId = state.blocks.firstOrNull { it.isSelected }?.id,
        )
        adapter.translatingIds = state.translatingIds
        adapter.accurateBlockId = state.accurateBlockId
        // Final review I2: номер едет в элементе — DiffUtil перерисовывает
        // карточки, у которых сдвинулась позиция.
        adapter.submitList(
            state.blocks.mapIndexed { index, block ->
                NumberedBlock(index + 1, block)
            }
        )
        lastBlocks = state.blocks
        updateLanguageButtons(state.language)


        val newSelectedText = state.blocks.firstOrNull { it.isSelected }?.originalText
        val newSelectedId = state.blocks.firstOrNull { it.isSelected }?.id
        if (newSelectedId != selectedBlockId) { latinShown = false; selectedBlockId = newSelectedId }
        selectedBlockText = newSelectedText
        renderTts(ttsController.state.value)

        editBackCallback.isEnabled = state.editActive
        syncViewVisibility()
    }

    private fun updateLanguageButtons(language: Language) {
        val active = ContextCompat.getColor(this, R.color.nkarlens_blue)
        val inactive = ContextCompat.getColor(this, R.color.nkarlens_muted)
        binding.languageRu.setTextColor(if (language == Language.RU) active else inactive)
        binding.languageEn.setTextColor(if (language == Language.EN) active else inactive)
    }

    private fun levelPriority(level: AppLog.Level): Int = when (level) {
        AppLog.Level.DEBUG -> android.util.Log.DEBUG
        AppLog.Level.INFO -> android.util.Log.INFO
        AppLog.Level.WARN -> android.util.Log.WARN
        AppLog.Level.ERROR -> android.util.Log.ERROR
    }

    private fun scrollToBlock(id: Int) {
        val position = lastBlocks.indexOfFirst { it.id == id }
        if (position >= 0) {
            (binding.blocksList.layoutManager as LinearLayoutManager)
                .smoothScrollToPosition(binding.blocksList, null, position)
        }
    }

    private fun openCamera() {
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
        if (viewModel.state.value?.lensActive == true) {
            val granted = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.CAMERA,
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                onLensCameraError("lens-open")
                return
            }
            binding.lensStatus.text = getString(R.string.lens_starting)
            binding.lensStatus.visibility = View.VISIBLE
            try {
                startCamera()
            } catch (e: Exception) {
                onLensCameraError("lens-frame")
            }
        }
    }

    override fun onPause() {
        super.onPause()
        stopCamera()
    }

    override fun onDestroy() {
        if (::ttsController.isInitialized) ttsController.release()
        stopCamera()
        super.onDestroy()
    }

    private fun stopCamera() {
        try { cameraProvider?.unbindAll() } catch (_: Exception) {}
        camera = null
        frameAnalyzer = null
        cameraProvider = null
        cameraExecutor?.shutdown()
        cameraExecutor = null
        torchOn = false
        if (::binding.isInitialized) {
            binding.lensTorch.text = getString(R.string.lens_torch)
        }
    }

    private var cameraExecutor: java.util.concurrent.ExecutorService? = null
    private var cameraProvider: androidx.camera.lifecycle.ProcessCameraProvider? = null
    private var camera: androidx.camera.core.Camera? = null
    private var frameAnalyzer: dev.nkarlens.lens.FrameAnalyzer? = null
    private var torchOn = false

    private fun toggleTorch() {
        val cam = camera ?: return
        if (cam.cameraInfo.hasFlashUnit() != true) return
        torchOn = !torchOn
        cam.cameraControl.enableTorch(torchOn)
        binding.lensTorch.text = if (torchOn) {
            getString(R.string.lens_torch_on)
        } else {
            getString(R.string.lens_torch)
        }
    }

    private fun captureNow() {
        val closed = camera?.cameraInfo?.cameraState?.value?.type ==
            androidx.camera.core.CameraState.Type.CLOSED
        if (camera == null || cameraProvider == null || closed) {
            try {
                startCamera()
            } catch (e: Exception) {
                onLensCameraError("analyzer")
                return
            }
        }
        binding.lensStatus.visibility = View.GONE
        frameAnalyzer?.requestCapture()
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
            val analyzer = dev.nkarlens.lens.FrameAnalyzer(
                onFrame = { bitmap -> viewModel.processLensFrame(bitmap) },
                onCapture = { bitmap -> viewModel.processCapturedFrame(bitmap) },
            )
            frameAnalyzer = analyzer
            imageAnalysis.setAnalyzer(executor, analyzer)
            val cameraSelector = androidx.camera.core.CameraSelector.DEFAULT_BACK_CAMERA
            cameraProvider.unbindAll()
            val bound = cameraProvider.bindToLifecycle(this, cameraSelector, preview, imageAnalysis)
            camera = bound
            val hasFlash = bound.cameraInfo.hasFlashUnit()
            binding.lensTorch.visibility = if (hasFlash) View.VISIBLE else View.GONE
            binding.lensTorch.isEnabled = hasFlash
            binding.lensTorch.text = getString(R.string.lens_torch)
            torchOn = false
            binding.lensStatus.visibility = View.GONE
        } catch (e: Exception) {
            executor.shutdown()
            cameraExecutor = null
            camera = null
            frameAnalyzer = null
            cameraProvider = null
            throw e
        }
    }

    private fun enterLens() {
        val granted = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.CAMERA,
        ) == PackageManager.PERMISSION_GRANTED
        if (!granted) {
            requestCameraPermission.launch(Manifest.permission.CAMERA)
            return
        }
        viewModel.setLensMode(true)
        binding.lensStatus.text = getString(R.string.lens_starting)
        binding.lensStatus.visibility = View.VISIBLE
        syncViewVisibility()
        try {
            startCamera()
        } catch (e: Exception) {
            onLensCameraError("torch")
        }
    }

    private fun exitLens() {
        viewModel.setLensMode(false)
        stopCamera()
        binding.lensStatus.text = getString(R.string.lens_starting)
        binding.lensStatus.visibility = View.VISIBLE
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
        binding.lensContainer.visibility = if (lensActive) View.VISIBLE else View.GONE
        binding.editContainer.visibility = if (editActive) View.VISIBLE else View.GONE

        val listViews = listOf(
            binding.headerRow,
            binding.photoFrame,
            binding.statusRow,
            binding.actionRow,
            binding.editFrames,
            binding.installModel,
            binding.copyShareRow,
            binding.lensToggle,
            binding.blocksList,
            binding.lowConfidenceBanner,
            binding.ttsPanel,
        )
        val density = resources.displayMetrics.density
        val padH = (16 * density).toInt()
        val padV = (12 * density).toInt()
        when {
            lensActive -> {
                listViews.forEach { it.visibility = View.GONE }
                // Ruling 1: lens keeps the legacy fixed photo frame params.
                (binding.photoFrame.layoutParams as android.widget.LinearLayout.LayoutParams).apply {
                    height = (260 * density).toInt()
                    weight = 0f
                }
                binding.root.setPadding(padH, padV, padH, padV)
                binding.toolbar.visibility = View.VISIBLE
            }
            editActive -> {
                // v1.4 edit mode: the fullscreen frame editor owns the window —
                // list chrome (toolbar included) and root padding go away.
                // editContainer is wired in Task 7; until then this branch only
                // proves the mode switch.
                listViews.forEach { it.visibility = View.GONE }
                binding.root.setPadding(0, 0, 0, 0)
                binding.toolbar.visibility = View.GONE
            }
            else -> {
                // Ruling 1: list mode — photo takes ~60% of the split (weight 3 vs 2).
                (binding.photoFrame.layoutParams as android.widget.LinearLayout.LayoutParams).apply {
                    height = 0
                    weight = 3f
                }
                binding.headerRow.visibility = View.VISIBLE
                binding.photoFrame.visibility = View.VISIBLE
                binding.statusRow.visibility = View.VISIBLE
                binding.actionRow.visibility = View.VISIBLE
                binding.editFrames.visibility = View.VISIBLE
                binding.installModel.visibility = View.VISIBLE
                binding.copyShareRow.visibility = View.VISIBLE
                binding.lensToggle.visibility = View.VISIBLE
                binding.blocksList.visibility = View.VISIBLE
                binding.lowConfidenceBanner.visibility =
                    if (state?.lowConfidence == true) View.VISIBLE else View.GONE
                binding.ttsPanel.visibility =
                    if (state?.blocks?.any { it.isSelected } == true) View.VISIBLE else View.GONE
                binding.root.setPadding(padH, padV, padH, padV)
                binding.toolbar.visibility = View.VISIBLE
            }
        }
    }

    private fun onLensPermissionDenied() {
        toggleModeItem?.isVisible = false
        exitLens()
        // The entry point disappears for the rest of the session (spec §2.2).
        binding.lensToggle.visibility = View.GONE
        Toast.makeText(this, R.string.lens_permission_denied, Toast.LENGTH_SHORT).show()
    }

    private fun onLensCameraError(source: String) {
        AppLog.w("CAM", "lens error: $source")
        exitLens()
        Toast.makeText(this, R.string.lens_camera_error, Toast.LENGTH_SHORT).show()
    }
}
