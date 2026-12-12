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
    private val textPadding = 4f * density

    private val transliteratedIds = mutableSetOf<Int>()
    private var transliterationTarget = TransliterationTarget.LATIN_READABLE
    private var transliterationEnabled = true

    private val rectPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        // 75% dark translucent plate: the photo texture stays visible, while
        // the translation replaces the original text instead of competing with it.
        color = 0xBF000000.toInt()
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
    private val speakerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeWidth = 1.7f * density
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 13f * density
    }
    private val labelBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = 0xCC000000.toInt()
    }
    private val correctionStripePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = 0xCC2F6FED.toInt()
    }
    private val correctionStripeWidth = 3f * density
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

    fun setTransliterationTarget(target: TransliterationTarget) {
        if (transliterationTarget == target) return
        transliterationTarget = target
        transliteratedIds.clear()
        invalidate()
    }

    fun setTransliterationEnabled(enabled: Boolean) {
        if (transliterationEnabled == enabled) return
        transliterationEnabled = enabled
        if (!enabled) transliteratedIds.clear()
        invalidate()
    }

    interface Callbacks {
        fun onBlockTap(item: LensOverlayItem)
        fun onSpeakBlock(item: LensOverlayItem)
    }

    sealed class TapTarget {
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

            // Buttons occupy the block's top-right corner. Reserve that strip
            // for them so the label never runs underneath the circles.
            val layout = overlayButtonLayout(mapped, density)
            val reservedRight = if (layout.radius > 0f) {
                (mapped.right - (layout.speakCx - layout.radius) + textPadding)
                    .coerceAtLeast(0f)
            } else {
                0f
            }
            if (item.id in translatingIds) {
                // Task 8: busy indicator — dim the block and show "переводится…".
                canvas.drawRoundRect(rect, cornerRadius, cornerRadius, dimPaint)
                drawBusyLabel(canvas, rect)
            } else {
                val transliterated = item.id in transliteratedIds
                val displayText = if (transliterated) {
                    ArmenianTransliterator.transliterate(item.originalText, transliterationTarget)
                } else {
                    item.translatedText
                }
                drawLabel(
                    canvas,
                    rect,
                    displayText,
                    corrected = !transliterated && item.correctionCount > 0,
                    reservedRight = reservedRight,
                )
            }

            // Two independent actions: T toggles transliteration; the speaker
            // speaks the Armenian original. The speaker sits left of T.
            // The buttons shrink with a small block so they never cover its text.
            if (layout.radius > 0f) {
                speakerPaint.strokeWidth = minOf(1.7f * density, layout.speakerScale * 0.2f)
                canvas.drawCircle(layout.speakCx, layout.speakCy, layout.radius, buttonPaint)
                drawSpeakerIcon(canvas, layout.speakCx, layout.speakCy, layout.speakerScale)
                if (transliterationEnabled) {
                    canvas.drawCircle(
                        layout.transcribeCx,
                        layout.transcribeCy,
                        layout.radius,
                        buttonPaint,
                    )
                    buttonTextPaint.textSize = layout.textSize
                    canvas.drawText(
                        "T",
                        layout.transcribeCx,
                        buttonBaseline(layout.transcribeCy),
                        buttonTextPaint,
                    )
                }
            }
        }
    }

    private fun drawSpeakerIcon(canvas: Canvas, cx: Float, cy: Float, s: Float) {
        val path = android.graphics.Path().apply {
            moveTo(cx - s * 0.75f, cy - s * 0.3f)
            lineTo(cx - s * 0.3f, cy - s * 0.3f)
            lineTo(cx + s * 0.15f, cy - s * 0.7f)
            lineTo(cx + s * 0.15f, cy + s * 0.7f)
            lineTo(cx - s * 0.3f, cy + s * 0.3f)
            lineTo(cx - s * 0.75f, cy + s * 0.3f)
            close()
        }
        canvas.drawPath(path, speakerPaint)
        canvas.drawArc(
            cx - s * 0.15f, cy - s * 0.55f,
            cx + s * 0.95f, cy + s * 0.55f,
            -55f, 110f, false, speakerPaint,
        )
        canvas.drawArc(
            cx - s * 0.15f, cy - s * 0.9f,
            cx + s * 1.45f, cy + s * 0.9f,
            -55f, 110f, false, speakerPaint,
        )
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
     * Draws the translation as a wrapped, ellipsized label inside the block.
     *
     * The label never grows past the block bounds: overlapping plaques were
     * confusing on dense receipts. [reservedRight] keeps the text clear of the
     * speaker/T circles, so buttons stay outside the text column. For a tiny
     * block the label is clipped to its height; the tap still translates it.
     */
    private fun drawLabel(
        canvas: Canvas,
        rect: RectF,
        text: String,
        corrected: Boolean,
        reservedRight: Float,
    ) {
        if (text.isBlank()) return
        val availableWidth = (rect.width() - 2 * textPadding - reservedRight).toInt()
        if (availableWidth <= 0) return
        // Match the original block's apparent text size so the translation fits the block.
        textPaint.textSize = (rect.height() * 0.55f).coerceIn(8f * density, 13f * density)
        val lineHeight = textPaint.descent() - textPaint.ascent()
        val maxLines = minOf(
            MAX_LABEL_LINES,
            ((rect.height() - 2 * textPadding) / lineHeight).toInt(),
        )
        if (maxLines <= 0) return
        val layout = StaticLayout.Builder
            .obtain(text, 0, text.length, textPaint, availableWidth)
            .setMaxLines(maxLines)
            .setEllipsize(TextUtils.TruncateAt.END)
            .setIncludePad(false)
            .build()
        val stripe = if (corrected) correctionStripeWidth else 0f
        val labelWidth = minOf(
            layout.width + 2 * textPadding + stripe,
            rect.width(),
        )
        val labelHeight = minOf(layout.height + 2 * textPadding, rect.height())
        val label = RectF(
            rect.left,
            rect.top,
            rect.left + labelWidth,
            rect.top + labelHeight,
        )
        canvas.drawRoundRect(label, cornerRadius, cornerRadius, labelBgPaint)
        if (stripe > 0f) {
            val stripeRect = RectF(label.left, label.top, label.left + stripe, label.bottom)
            canvas.drawRoundRect(stripeRect, cornerRadius, cornerRadius, correctionStripePaint)
        }
        canvas.save()
        canvas.clipRect(label)
        canvas.translate(rect.left + textPadding + stripe, rect.top + textPadding)
        layout.draw(canvas)
        canvas.restore()
    }

    private fun buttonBaseline(centerY: Float): Float =
        centerY - (buttonTextPaint.descent() + buttonTextPaint.ascent()) / 2f

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.action != MotionEvent.ACTION_DOWN) return super.onTouchEvent(event)
        if (width <= 0 || height <= 0 || frameWidth <= 0 || frameHeight <= 0) return false
        val transform = CoordinateMapper.fillTransform(frameWidth, frameHeight, width, height)
        val target = findTapped(
            event.x,
            event.y,
            width,
            height,
            items,
            transform,
            density,
            transliterationEnabled,
        )
        when (target) {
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
            transliterationEnabled: Boolean = true,
        ): TapTarget? {
            if (viewW <= 0 || viewH <= 0) return null

            // 1. speaker then transcribe button area (both on the block top edge).
            // The visual circle may be tiny on a short block; keep a larger
            // invisible hit radius so the action is still reachable.
            for (item in items.asReversed()) {
                val mapped = transform.mapBox(item.bbox)
                val layout = overlayButtonLayout(mapped, density)
                if (layout.radius <= 0f) continue
                val hitRadius = maxOf(layout.radius, HIT_RADIUS_DP * density)
                val sdx = x - layout.speakCx
                val sdy = y - layout.speakCy
                if (sdx * sdx + sdy * sdy <= hitRadius * hitRadius) {
                    return TapTarget.Button(item)
                }
            }
            if (transliterationEnabled) {
                for (item in items.asReversed()) {
                    val mapped = transform.mapBox(item.bbox)
                    val layout = overlayButtonLayout(mapped, density)
                    if (layout.radius <= 0f) continue
                    val hitRadius = maxOf(layout.radius, HIT_RADIUS_DP * density)
                    val tdx = x - layout.transcribeCx
                    val tdy = y - layout.transcribeCy
                    if (tdx * tdx + tdy * tdy <= hitRadius * hitRadius) {
                        return TapTarget.Transcribe(item)
                    }
                }
            }

            // 2. block bbox (DF2: word hit-test removed so any text tap triggers
            // onBlockTap → translateLensBlock, matching the user's expectation
            // that a lens tap always means "translate this block")
            for (item in items.asReversed()) {
                val mapped = transform.mapBox(item.bbox)
                if (x >= mapped.left && x <= mapped.right && y >= mapped.top && y <= mapped.bottom) {
                    return TapTarget.Block(item)
                }
            }
            return null
        }

        private const val HIT_RADIUS_DP = 8f
        private const val MAX_LABEL_LINES = 4
    }
}