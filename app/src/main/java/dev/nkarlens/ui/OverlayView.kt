package dev.nkarlens.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import dev.nkarlens.R
import dev.nkarlens.domain.LensOverlayItem
import dev.nkarlens.ocr.OcrWord
import dev.nkarlens.text.ArmenianTransliterator
import dev.nkarlens.text.TransliterationTarget

/**
 * Renders translated blocks over the live camera preview and dispatches tap
 * callbacks. Geometry stays pure in [findTapped] so it can be unit-tested.
 */
class OverlayView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : View(context, attrs, defStyleAttr) {

    var callbacks: Callbacks? = null

    private var items: List<LensOverlayItem> = emptyList()
    private var frameWidth: Int = 0
    private var frameHeight: Int = 0
    private var rotationHint: Boolean = false
    private var translatingIds: Set<Int> = emptySet()

    private val density = resources.displayMetrics.density
    private val cornerRadius = 8f * density
    private val buttonSize = BUTTON_DP * density
    private val buttonGap = BUTTON_GAP_DP * density
    private val minLabelWidth = MIN_LABEL_WIDTH_DP * density
    private val textPadding = 4f * density

    private val transliteratedIds = mutableSetOf<Int>()

    private val rectPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = 0x66000000
    }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2f * density
        color = 0x99FFFFFF.toInt()
    }
    private val buttonPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = 0xCC2F6FED.toInt()
    }
    private val buttonTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 14f * density
        textAlign = Paint.Align.CENTER
    }
    private val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 13f * density
    }
    private val labelBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = 0xCC000000.toInt()
    }
    private val hintTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 16f * density
        textAlign = Paint.Align.CENTER
    }

    private val dimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = 0xAA000000.toInt()
    }
    private val busyTextPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 14f * density
        textAlign = Paint.Align.CENTER
    }

    fun setItems(
        items: List<LensOverlayItem>,
        frameWidth: Int,
        frameHeight: Int,
        rotationHint: Boolean = false,
        translatingIds: Set<Int> = emptySet(),
    ) {
        this.items = items
        this.frameWidth = frameWidth
        this.frameHeight = frameHeight
        this.rotationHint = rotationHint
        this.translatingIds = translatingIds
        transliteratedIds.retainAll(items.map { it.id }.toSet())
        invalidate()
    }

    interface Callbacks {
        fun onWordTap(item: LensOverlayItem, word: OcrWord)
        fun onBlockTap(item: LensOverlayItem)
        fun onSpeakBlock(item: LensOverlayItem)
    }

    sealed class TapTarget {
        data class Word(val item: LensOverlayItem, val word: OcrWord) : TapTarget()
        data class Block(val item: LensOverlayItem) : TapTarget()
        data class Button(val item: LensOverlayItem) : TapTarget()
        data class Transcribe(val item: LensOverlayItem) : TapTarget()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (width > 0 && height > 0 && rotationHint) drawRotationHint(canvas)
        if (width <= 0 || height <= 0 || frameWidth <= 0 || frameHeight <= 0) return
        val transform = CoordinateMapper.fillTransform(frameWidth, frameHeight, width, height)
        for (item in items) {
            val mapped = transform.mapBox(item.bbox)
            val rect = RectF(mapped.left, mapped.top, mapped.right, mapped.bottom)
            canvas.drawRoundRect(rect, cornerRadius, cornerRadius, rectPaint)
            canvas.drawRoundRect(rect, cornerRadius, cornerRadius, borderPaint)

            if (item.id in translatingIds) {
                // Task 8: busy indicator — dim the block and show "переводится…".
                canvas.drawRoundRect(rect, cornerRadius, cornerRadius, dimPaint)
                drawBusyLabel(canvas, rect)
            } else {
                val displayText = if (item.id in transliteratedIds) {
                    ArmenianTransliterator.transliterate(item.originalText, TransliterationTarget.ISO_9985)
                } else {
                    item.translatedText
                }
                drawLabel(canvas, rect, displayText)
            }

            // transcribe button sits on the top-right corner of the block (speak hidden for now)
            val transcribeCx = mapped.right - buttonSize / 2f
            val transcribeCy = mapped.top + buttonSize / 2f
            canvas.drawCircle(transcribeCx, transcribeCy, buttonSize / 2f, buttonPaint)
            canvas.drawText("T", transcribeCx, buttonBaseline(transcribeCy), buttonTextPaint)
        }
    }

    /** Draws the "переводится…" label centered in the block rect. */
    private fun drawBusyLabel(canvas: Canvas, rect: RectF) {
        val text = resources.getString(R.string.lens_translating)
        val metrics = busyTextPaint.fontMetrics
        val textWidth = busyTextPaint.measureText(text)
        val plaqueW = textWidth + 2 * textPadding
        val plaqueH = (metrics.descent - metrics.ascent) + 2 * textPadding
        val left = rect.left + (rect.width() - plaqueW) / 2f
        val top = rect.top + (rect.height() - plaqueH) / 2f
        val plaque = RectF(left, top, left + plaqueW, top + plaqueH)
        canvas.drawRoundRect(plaque, cornerRadius, cornerRadius, labelBgPaint)
        canvas.drawText(
            text,
            plaque.centerX(),
            plaque.top + textPadding - metrics.ascent,
            busyTextPaint,
        )
    }

    /** Banner along the top edge: the page looks sideways, so the camera should be turned. */
    private fun drawRotationHint(canvas: Canvas) {
        val text = resources.getString(R.string.lens_rotate_hint)
        val padH = 12f * density
        val padV = 8f * density
        val metrics = hintTextPaint.fontMetrics
        val textWidth = hintTextPaint.measureText(text)
        val left = (width - textWidth - 2 * padH) / 2f
        val top = 8f * density
        val plaque = RectF(
            left,
            top,
            left + textWidth + 2 * padH,
            top + (metrics.descent - metrics.ascent) + 2 * padV,
        )
        canvas.drawRoundRect(plaque, cornerRadius, cornerRadius, labelBgPaint)
        canvas.drawText(text, plaque.centerX(), plaque.top + padV - metrics.ascent, hintTextPaint)
    }

    /**
     * Draws the translation as a wrapped, ellipsized label anchored to the block's top-left
     * corner. The label may grow downwards past the block so long translations stay readable.
     */
    private fun drawLabel(canvas: Canvas, rect: RectF, text: String) {
        if (text.isBlank()) return
        val availableWidth = (maxOf(rect.width(), minLabelWidth) - 2 * textPadding).toInt()
        if (availableWidth <= 0) return
        // Match the original block's apparent text size so the translation fits the block.
        textPaint.textSize = (rect.height() * 0.55f).coerceIn(8f * density, 13f * density)
        val layout = StaticLayout.Builder
            .obtain(text, 0, text.length, textPaint, availableWidth)
            .setMaxLines(MAX_LABEL_LINES)
            .setEllipsize(TextUtils.TruncateAt.END)
            .setIncludePad(false)
            .build()
        val left = rect.left.coerceIn(0f, maxOf(0f, width - layout.width - 2 * textPadding))
        val label = RectF(
            left,
            rect.top,
            left + layout.width + 2 * textPadding,
            rect.top + layout.height + 2 * textPadding,
        )
        canvas.drawRoundRect(label, cornerRadius, cornerRadius, labelBgPaint)
        canvas.save()
        canvas.translate(left + textPadding, rect.top + textPadding)
        layout.draw(canvas)
        canvas.restore()
    }

    private fun buttonBaseline(centerY: Float): Float =
        centerY - (buttonTextPaint.descent() + buttonTextPaint.ascent()) / 2f

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.action != MotionEvent.ACTION_DOWN) return super.onTouchEvent(event)
        if (width <= 0 || height <= 0 || frameWidth <= 0 || frameHeight <= 0) return false
        val transform = CoordinateMapper.fillTransform(frameWidth, frameHeight, width, height)
        val target = findTapped(event.x, event.y, width, height, items, transform, density)
        when (target) {
            is TapTarget.Word -> callbacks?.onWordTap(target.item, target.word)
            is TapTarget.Block -> callbacks?.onBlockTap(target.item)
            is TapTarget.Button -> callbacks?.onSpeakBlock(target.item)
            is TapTarget.Transcribe -> {
                if (target.item.id in transliteratedIds) {
                    transliteratedIds.remove(target.item.id)
                } else {
                    transliteratedIds.add(target.item.id)
                }
                invalidate()
            }
            null -> {}
        }
        if (target != null) {
            performClick()
            return true
        }
        return super.onTouchEvent(event)
    }

    override fun performClick(): Boolean {
        return super.performClick()
    }

    companion object {
        fun findTapped(
            x: Float,
            y: Float,
            viewW: Int,
            viewH: Int,
            items: List<LensOverlayItem>,
            transform: Transform,
            density: Float = 1f,
        ): TapTarget? {
            if (viewW <= 0 || viewH <= 0) return null

            val buttonSize = BUTTON_DP * density
            val buttonGap = BUTTON_GAP_DP * density
            val buttonRadius = buttonSize / 2f
            val wordTolerance = 8f * density
            // 1. transcribe button area (speak hidden for now)
            for (item in items.asReversed()) {
                val mapped = transform.mapBox(item.bbox)
                val transcribeCx = mapped.right - buttonRadius
                val transcribeCy = mapped.top + buttonRadius
                val tdx = x - transcribeCx
                val tdy = y - transcribeCy
                if (tdx * tdx + tdy * tdy <= buttonRadius * buttonRadius) {
                    return TapTarget.Transcribe(item)
                }
            }

            // 2. word hit-test
            val (ix, iy) = transform.unmapPoint(x, y)
            var best: Pair<LensOverlayItem, OcrWord>? = null
            var bestDist = Float.MAX_VALUE
            for (item in items) {
                for (word in item.words) {
                    val b = word.bbox
                    val dx = when {
                        ix < b.left -> (b.left - ix).toFloat()
                        ix > b.right -> (ix - b.right).toFloat()
                        else -> 0f
                    }
                    val dy = when {
                        iy < b.top -> (b.top - iy).toFloat()
                        iy > b.bottom -> (iy - b.bottom).toFloat()
                        else -> 0f
                    }
                    val dist = dx * dx + dy * dy
                    if (dist <= wordTolerance * wordTolerance && dist < bestDist) {
                        bestDist = dist
                        best = item to word
                    }
                }
            }
            if (best != null) return TapTarget.Word(best.first, best.second)

            // 3. block bbox
            for (item in items.asReversed()) {
                val mapped = transform.mapBox(item.bbox)
                if (x >= mapped.left && x <= mapped.right && y >= mapped.top && y <= mapped.bottom) {
                    return TapTarget.Block(item)
                }
            }
            return null
        }

        private const val BUTTON_DP = 24f
        private const val BUTTON_GAP_DP = 4f
        private const val MIN_LABEL_WIDTH_DP = 120f
        private const val MAX_LABEL_LINES = 4
    }
}