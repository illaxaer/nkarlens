package dev.nkarlens.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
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

    private val density = resources.displayMetrics.density
    private val cornerRadius = 8f * density
    private val buttonSize = 32f * density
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
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 13f * density
    }

    fun setItems(items: List<LensOverlayItem>, frameWidth: Int, frameHeight: Int) {
        this.items = items
        this.frameWidth = frameWidth
        this.frameHeight = frameHeight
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
        if (width <= 0 || height <= 0 || frameWidth <= 0 || frameHeight <= 0) return
        val transform = CoordinateMapper.fillTransform(frameWidth, frameHeight, width, height)
        for (item in items) {
            val mapped = transform.mapBox(item.bbox)
            val rect = RectF(mapped.left, mapped.top, mapped.right, mapped.bottom)
            canvas.drawRoundRect(rect, cornerRadius, cornerRadius, rectPaint)
            canvas.drawRoundRect(rect, cornerRadius, cornerRadius, borderPaint)

            // translated text clipped inside the block
            canvas.save()
            canvas.clipRect(rect)
            val baseline = mapped.top + textPaint.textSize + textPadding
            val displayText = if (item.id in transliteratedIds) {
                ArmenianTransliterator.transliterate(item.originalText, TransliterationTarget.ISO_9985)
            } else {
                item.translatedText
            }
            canvas.drawText(displayText, mapped.left + textPadding, baseline, textPaint)
            canvas.restore()

            // transcribe circle button immediately left of speak button
            val transcribeCx = mapped.right - 16f * density - (32f + 4f) * density
            val transcribeCy = mapped.top + 16f * density
            canvas.drawCircle(transcribeCx, transcribeCy, buttonSize / 2f, buttonPaint)
            val transcribeTextBaseline = transcribeCy - (buttonTextPaint.descent() + buttonTextPaint.ascent()) / 2f
            canvas.drawText("T", transcribeCx, transcribeTextBaseline, buttonTextPaint)

            // speak circle button at top-right corner
            val speakCx = mapped.right - buttonSize / 2f
            val speakCy = mapped.top + buttonSize / 2f
            canvas.drawCircle(speakCx, speakCy, buttonSize / 2f, buttonPaint)
            val speakTextBaseline = speakCy - (buttonTextPaint.descent() + buttonTextPaint.ascent()) / 2f
            canvas.drawText("\uD83D\uDD0A", speakCx, speakTextBaseline, buttonTextPaint)
        }
    }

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

            val buttonDiameter = 32f * density
            val buttonRadius = buttonDiameter / 2f
            val wordTolerance = 8f * density

            // 1. button areas first
            for (item in items.asReversed()) {
                val mapped = transform.mapBox(item.bbox)
                // speak button
                val speakCx = mapped.right - 16f * density
                val speakCy = mapped.top + 16f * density
                val sdx = x - speakCx
                val sdy = y - speakCy
                if (sdx * sdx + sdy * sdy <= buttonRadius * buttonRadius) {
                    return TapTarget.Button(item)
                }
                // transcribe button
                val transcribeCx = mapped.right - 16f * density - (32f + 4f) * density
                val transcribeCy = mapped.top + 16f * density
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
    }
}