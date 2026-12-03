package dev.nkarlens.ui

import android.content.Context
import android.graphics.Typeface
import android.text.InputType
import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.widget.SwitchCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import dev.nkarlens.R
import dev.nkarlens.domain.StatusText
import dev.nkarlens.spell.NormalizerPreferences
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/**
 * User-facing settings: normalizer switches and translation quality.
 *
 * The translation-quality controls are always available, not debug-only.
 * Changes take effect for subsequent blocks; the current translation is not
 * restarted.
 */
object SettingsDialog {

    fun show(
        context: Context,
        normalizerStatus: StateFlow<StatusText>,
        translatorStatus: StateFlow<StatusText>,
        onChanged: () -> Unit = {},
        beamOverride: Int = 0,
        hybridMinWords: Int = 4,
        hybridConfidence: Int = 85,
        onBeamSelected: (Int) -> Unit = {},
        onHybridChanged: (Int, Int) -> Unit = { _, _ -> },
        onInstallModel: () -> Unit = {},
        uiLanguage: UiLanguage = UiLanguage.RU,
        onUiLanguageSelected: (UiLanguage) -> Unit = {},
        diagnosticsOcr: String = "",
        diagnosticsTranslator: String = "",
    ) {
        val prefs = NormalizerPreferences(
            context.getSharedPreferences(NormalizerPreferences.FILE, Context.MODE_PRIVATE),
        )
        val density = context.resources.displayMetrics.density
        val pad = (20 * density).toInt()
        val childIndent = (24 * density).toInt()

        val layout = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad / 2, pad, 0)
        }

        layout.addView(sectionTitle(context, R.string.ui_language_title, density))
        val uiLanguageLabels = context.resources.getStringArray(R.array.ui_language_labels)
        val uiLanguageSpinner = Spinner(context).apply {
            adapter = ArrayAdapter.createFromResource(
                context,
                R.array.ui_language_labels,
                android.R.layout.simple_spinner_item,
            ).apply {
                setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
            }
            setSelection(uiLanguage.ordinal)
            contentDescription = context.getString(
                R.string.ui_language_desc,
                uiLanguageLabels[uiLanguage.ordinal],
            )
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        }
        uiLanguageSpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(
                parent: AdapterView<*>?,
                view: View?,
                position: Int,
                id: Long,
            ) {
                val selected = UiLanguage.entries[position]
                uiLanguageSpinner.contentDescription = context.getString(
                    R.string.ui_language_desc,
                    uiLanguageLabels[position],
                )
                if (selected != uiLanguage) onUiLanguageSelected(selected)
            }

            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
        }
        layout.addView(uiLanguageSpinner)
        layout.addView(hint(context, R.string.ui_language_hint, density))
        layout.addView(divider(context, density))

        val normalizerStatusView = statusLine(context, normalizerStatus.value, density)
        val translatorStatusView = statusLine(context, translatorStatus.value, density)
        layout.addView(normalizerStatusView)
        layout.addView(translatorStatusView)
        layout.addView(
            Button(context).apply {
                setText(R.string.install_model)
                isAllCaps = false
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    (48 * density).toInt(),
                )
                setOnClickListener { onInstallModel() }
            },
        )
        layout.addView(divider(context, density))

        val master = switchRow(
            context, R.string.normalizer_master, R.string.normalizer_master_hint,
            prefs.enabled, density, 0,
        )
        val edge = switchRow(
            context, R.string.normalizer_edge, R.string.normalizer_edge_hint,
            prefs.edge, density, childIndent,
        )
        val homoglyph = switchRow(
            context, R.string.normalizer_homoglyph, R.string.normalizer_homoglyph_hint,
            prefs.homoglyph, density, childIndent,
        )
        val service = switchRow(
            context, R.string.normalizer_service, R.string.normalizer_service_hint,
            prefs.service, density, childIndent,
        )
        val showCorrected = switchRow(
            context, R.string.normalizer_show_corrected, R.string.normalizer_show_corrected_hint,
            prefs.showCorrectedOriginal, density, 0,
        )

        for (row in listOf(master, edge, homoglyph, service, showCorrected)) {
            layout.addView(row.block)
        }

        layout.addView(divider(context, density))
        layout.addView(sectionTitle(context, R.string.translation_quality, density))

        layout.addView(label(context, R.string.translation_mode, density))
        val modeSpinner = Spinner(context).apply {
            adapter = ArrayAdapter.createFromResource(
                context,
                R.array.translation_mode_labels,
                android.R.layout.simple_spinner_item,
            ).apply {
                setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
            }
            setSelection(TranslationQuality.beamIndex(beamOverride))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        }
        modeSpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(
                parent: AdapterView<*>?,
                view: View?,
                position: Int,
                id: Long,
            ) {
                onBeamSelected(TranslationQuality.BEAM_VALUES[position])
            }

            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
        }
        layout.addView(modeSpinner)
        layout.addView(hint(context, R.string.translation_mode_hint, density))

        layout.addView(label(context, R.string.hybrid_min_words, density))
        val minInput = numberInput(context, hybridMinWords)
        layout.addView(minInput)
        layout.addView(hint(context, R.string.hybrid_min_words_hint, density))

        layout.addView(label(context, R.string.hybrid_confidence, density))
        val confInput = numberInput(context, hybridConfidence)
        layout.addView(confInput)
        layout.addView(hint(context, R.string.hybrid_confidence_hint, density))

        if (diagnosticsOcr.isNotBlank() || diagnosticsTranslator.isNotBlank()) {
            layout.addView(divider(context, density))
            layout.addView(sectionTitle(context, R.string.diagnostics_title, density))
            if (diagnosticsOcr.isNotBlank()) {
                layout.addView(
                    infoLine(
                        context,
                        context.getString(R.string.diagnostics_ocr, diagnosticsOcr),
                        density,
                    ),
                )
            }
            if (diagnosticsTranslator.isNotBlank()) {
                layout.addView(
                    infoLine(
                        context,
                        context.getString(R.string.diagnostics_translator, diagnosticsTranslator),
                        density,
                    ),
                )
            }
        }

        val scroll = ScrollView(context).apply {
            addView(
                layout,
                ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ),
            )
        }

        val categoryRows = listOf(edge, homoglyph, service)
        fun updateCategories() {
            val on = master.switch.isChecked
            for (row in categoryRows) {
                row.switch.isEnabled = on
                row.block.alpha = if (on) 1f else 0.5f
            }
        }
        updateCategories()

        master.switch.setOnCheckedChangeListener { _, checked ->
            prefs.enabled = checked
            updateCategories()
            onChanged()
        }
        edge.switch.setOnCheckedChangeListener { _, checked ->
            prefs.edge = checked
            onChanged()
        }
        homoglyph.switch.setOnCheckedChangeListener { _, checked ->
            prefs.homoglyph = checked
            onChanged()
        }
        service.switch.setOnCheckedChangeListener { _, checked ->
            prefs.service = checked
            onChanged()
        }
        showCorrected.switch.setOnCheckedChangeListener { _, checked ->
            prefs.showCorrectedOriginal = checked
            onChanged()
        }

        val dialog = AlertDialog.Builder(context)
            .setTitle(R.string.settings_title)
            .setView(scroll)
            .setNeutralButton(R.string.normalizer_reset, null)
            .setPositiveButton(R.string.normalizer_done, null)
            .create()

        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
                prefs.reset()
                master.switch.isChecked = prefs.enabled
                edge.switch.isChecked = prefs.edge
                homoglyph.switch.isChecked = prefs.homoglyph
                service.switch.isChecked = prefs.service
                showCorrected.switch.isChecked = prefs.showCorrectedOriginal
                updateCategories()
                modeSpinner.setSelection(0)
                minInput.setText(DEFAULT_MIN_WORDS.toString())
                confInput.setText(DEFAULT_CONFIDENCE.toString())
                onBeamSelected(TranslationQuality.BEAM_VALUES[0])
                onHybridChanged(DEFAULT_MIN_WORDS, DEFAULT_CONFIDENCE)
                onChanged()
            }
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val min = minInput.text.toString().toIntOrNull()
                val conf = confInput.text.toString().toIntOrNull()
                if (min != null && conf != null) {
                    onHybridChanged(
                        TranslationQuality.clampMinWords(min),
                        TranslationQuality.clampConfidence(conf),
                    )
                }
                dialog.dismiss()
            }
        }

        val owner = context as? LifecycleOwner
        if (owner != null) {
            val statusJob = owner.lifecycleScope.launch {
                owner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                    launch { normalizerStatus.collect { normalizerStatusView.text = it.format(context) } }
                    launch { translatorStatus.collect { translatorStatusView.text = it.format(context) } }
                }
            }
            dialog.setOnDismissListener { statusJob.cancel() }
        }
        dialog.show()
    }

    private const val DEFAULT_MIN_WORDS = 4
    private const val DEFAULT_CONFIDENCE = 85

    private data class SwitchRow(val switch: SwitchCompat, val block: LinearLayout)

    private fun switchRow(
        context: Context,
        textRes: Int,
        hintRes: Int,
        checked: Boolean,
        density: Float,
        indent: Int,
    ): SwitchRow {
        val switch = SwitchCompat(context).apply {
            setText(textRes)
            isChecked = checked
            setPadding(indent, 0, 0, 0)
            // SwitchCompat concatenates textOn/textOff with bidi marks into the
            // accessibility text; keep the visible label clean.
            textOn = ""
            textOff = ""
        }
        val description = hint(context, hintRes, density).apply {
            setPadding(indent, 0, 0, 0)
        }
        val block = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(switch)
            addView(description)
        }
        return SwitchRow(switch, block)
    }

    private fun numberInput(context: Context, value: Int): EditText =
        EditText(context).apply {
            inputType = InputType.TYPE_CLASS_NUMBER
            setText(value.toString())
        }

    private fun divider(context: Context, density: Float): View =
        View(context).apply {
            setBackgroundColor(0x1F000000)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                (1 * density).toInt().coerceAtLeast(1),
            ).apply { topMargin = (12 * density).toInt() }
        }

    private fun sectionTitle(context: Context, textRes: Int, density: Float): TextView =
        TextView(context).apply {
            setText(textRes)
            setTypeface(typeface, Typeface.BOLD)
            setPadding(0, (12 * density).toInt(), 0, 0)
        }

    private fun label(context: Context, textRes: Int, density: Float): TextView =
        TextView(context).apply {
            setText(textRes)
            setPadding(0, (10 * density).toInt(), 0, 0)
        }

    private fun hint(context: Context, textRes: Int, density: Float): TextView =
        TextView(context).apply {
            setText(textRes)
            textSize = 12f
            setPadding(0, (2 * density).toInt(), 0, 0)
            alpha = 0.7f
        }

    private fun infoLine(context: Context, text: String, density: Float): TextView =
        TextView(context).apply {
            this.text = text
            textSize = 12f
            setPadding(0, (4 * density).toInt(), 0, 0)
            alpha = 0.7f
        }

    private fun statusLine(context: Context, status: StatusText, density: Float): TextView =
        TextView(context).apply {
            text = status.format(context)
            textSize = 12f
            setPadding(0, (2 * density).toInt(), 0, 0)
        }
}
