package dev.nkarlens.ui

import android.content.Context
import android.widget.LinearLayout
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.widget.SwitchCompat
import dev.nkarlens.R
import dev.nkarlens.spell.NormalizerPreferences

/**
 * Minimal normalizer settings, reachable from the overflow menu.
 *
 * The dialog is built in code: the app has no settings screen yet and this
 * feature only needs five switches. Changes take effect for the next blocks;
 * the current translation is not restarted.
 */
object SettingsDialog {

    fun show(context: Context, onChanged: () -> Unit = {}) {
        val prefs = NormalizerPreferences(
            context.getSharedPreferences(NormalizerPreferences.FILE, Context.MODE_PRIVATE),
        )
        val density = context.resources.displayMetrics.density
        val pad = (20 * density).toInt()

        val layout = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad / 2, pad, 0)
        }

        val master = switch(context, R.string.normalizer_master, prefs.enabled)
        val edge = switch(context, R.string.normalizer_edge, prefs.edge)
        val homoglyph = switch(context, R.string.normalizer_homoglyph, prefs.homoglyph)
        val service = switch(context, R.string.normalizer_service, prefs.service)
        val showCorrected = switch(
            context,
            R.string.normalizer_show_corrected,
            prefs.showCorrectedOriginal,
        )

        val childIndent = (24 * density).toInt()
        for (child in listOf(edge, homoglyph, service)) {
            child.setPadding(childIndent, 0, 0, 0)
        }

        for (view in listOf(master, edge, homoglyph, service, showCorrected)) {
            layout.addView(view)
        }

        fun updateCategories() {
            val on = master.isChecked
            for (child in listOf(edge, homoglyph, service)) {
                child.isEnabled = on
                child.alpha = if (on) 1f else 0.5f
            }
        }
        updateCategories()

        master.setOnCheckedChangeListener { _, checked ->
            prefs.enabled = checked
            updateCategories()
            onChanged()
        }
        edge.setOnCheckedChangeListener { _, checked ->
            prefs.edge = checked
            onChanged()
        }
        homoglyph.setOnCheckedChangeListener { _, checked ->
            prefs.homoglyph = checked
            onChanged()
        }
        service.setOnCheckedChangeListener { _, checked ->
            prefs.service = checked
            onChanged()
        }
        showCorrected.setOnCheckedChangeListener { _, checked ->
            prefs.showCorrectedOriginal = checked
            onChanged()
        }

        val dialog = AlertDialog.Builder(context)
            .setTitle(R.string.settings_title)
            .setView(layout)
            .setNegativeButton(R.string.normalizer_reset, null)
            .setPositiveButton(R.string.normalizer_done, null)
            .create()

        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setOnClickListener {
                prefs.reset()
                master.isChecked = prefs.enabled
                edge.isChecked = prefs.edge
                homoglyph.isChecked = prefs.homoglyph
                service.isChecked = prefs.service
                showCorrected.isChecked = prefs.showCorrectedOriginal
                updateCategories()
                onChanged()
            }
        }
        dialog.show()
    }

    private fun switch(context: Context, textRes: Int, checked: Boolean): SwitchCompat =
        SwitchCompat(context).apply {
            setText(textRes)
            isChecked = checked
        }
}
