package dev.nkarlens.ui

import android.content.Context
import android.util.AttributeSet
import android.view.LayoutInflater
import android.widget.FrameLayout
import android.widget.TextView
import dev.nkarlens.R

/**
 * Inline, snackbar-like message bar. AppCompat has no Snackbar and the project
 * deliberately avoids Material Components, so this is the local replacement:
 * a dark rounded strip with one optional action.
 */
class MessageBarView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : FrameLayout(context, attrs, defStyleAttr) {

    private val messageText: TextView
    private val messageAction: TextView
    private val autoHide = Runnable { hide() }

    init {
        LayoutInflater.from(context).inflate(R.layout.view_message_bar, this, true)
        messageText = findViewById(R.id.messageText)
        messageAction = findViewById(R.id.messageAction)
        visibility = GONE
    }

    fun show(
        message: String,
        actionLabel: String? = null,
        autoHideMs: Long = 5_000,
        action: (() -> Unit)? = null,
    ) {
        removeCallbacks(autoHide)
        messageText.text = message
        if (actionLabel == null) {
            messageAction.visibility = GONE
            messageAction.setOnClickListener(null)
        } else {
            messageAction.visibility = VISIBLE
            messageAction.text = actionLabel
            messageAction.setOnClickListener {
                hide()
                action?.invoke()
            }
        }
        visibility = VISIBLE
        if (autoHideMs > 0) {
            postDelayed(autoHide, autoHideMs)
        }
    }

    fun hide() {
        removeCallbacks(autoHide)
        visibility = GONE
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(autoHide)
        super.onDetachedFromWindow()
    }
}
