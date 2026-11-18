package dev.nkarlens.ui

import android.content.Context
import android.util.AttributeSet
import android.view.View

/**
 * Placeholder so the Lens layout compiles; Task 8 replaces this with the real
 * block-overlay rendering (setItems is a no-op stub until then).
 */
class OverlayView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : View(context, attrs, defStyleAttr) {

    fun setItems(items: List<*>?) {
        // Task 8 fills this in.
    }
}
