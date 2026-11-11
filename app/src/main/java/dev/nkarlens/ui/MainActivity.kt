package dev.nkarlens.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.recyclerview.widget.LinearLayoutManager
import dev.nkarlens.R
import dev.nkarlens.databinding.ActivityMainBinding
import dev.nkarlens.domain.Language
import dev.nkarlens.domain.TranslatedBlock
import java.io.File

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var adapter: BlockAdapter
    private val viewModel: NkarlensViewModel by viewModels()
    private var cameraUri: android.net.Uri? = null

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

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        adapter = BlockAdapter(object : BlockAdapter.Callbacks {
            override fun onSelect(id: Int) = viewModel.selectBlock(id)
            override fun onToggle(id: Int) = viewModel.toggleExpanded(id)
            override fun onEdit(block: TranslatedBlock) = showEditDialog(block)
            override fun onCopy(block: TranslatedBlock) =
                copyText(block.translation.ifBlank { block.originalText })
        })

        binding.blocksList.layoutManager = LinearLayoutManager(this)
        binding.blocksList.adapter = adapter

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

        viewModel.state.observe(this) { render(it) }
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

        binding.photoBox.setContent(
            image = state.image,
            boxes = state.blocks.map { it.id to it.bbox },
            selectedId = state.blocks.firstOrNull { it.isSelected }?.id,
        )
        adapter.submitList(state.blocks)
        updateLanguageButtons(state.language)
    }

    private fun updateLanguageButtons(language: Language) {
        val active = ContextCompat.getColor(this, R.color.nkarlens_blue)
        val inactive = ContextCompat.getColor(this, R.color.nkarlens_muted)
        binding.languageRu.setTextColor(if (language == Language.RU) active else inactive)
        binding.languageEn.setTextColor(if (language == Language.EN) active else inactive)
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
            takePicture.launch(uri)
        } catch (e: Exception) {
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
}
