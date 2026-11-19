package dev.nkarlens.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import androidx.core.content.ContextCompat
import dev.nkarlens.R
import dev.nkarlens.ocr.BoundingBox
import dev.nkarlens.ocr.OcrLine
import dev.nkarlens.ocr.OcrWord
import dev.nkarlens.selection.SelectionController
import kotlin.math.max
import kotlin.math.min

/**
 * Draws the photo and static OCR boxes. The image is fitted (letterboxed) inside the view; boxes
 * are mapped from OCR pixel coordinates to the fitted rectangle.
 */
class PhotoBoxView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : View(context, attrs, defStyleAttr) {

    private val density = resources.displayMetrics.density
    private val framePadding = 3f * density

    private var bitmap: Bitmap? = null
    private var boxes: List<Pair<Int, BoundingBox>> = emptyList()
    private var selectedId: Int? = null
    private val imageRect = RectF()
    private val boxRect = RectF()

    private var lines: List<OcrLine> = emptyList()
    private val selectionController = SelectionController()
    var selectedWord: OcrWord? = null
        set(value) { field = value; invalidate() }
    var onWordTap: ((OcrWord) -> Unit)? = null
    var onEmptyTap: (() -> Unit)? = null

    private var transform: Transform? = null

    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val boxPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.5f * density
        color = ContextCompat.getColor(context, R.color.nkarlens_blue)
    }
    private val selectedFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = 0x332F6FED
    }
    private val labelBackgroundPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = ContextCompat.getColor(context, R.color.nkarlens_blue)
    }
    private val labelTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 10f * density
        textAlign = Paint.Align.CENTER
        typeface = Typeface.DEFAULT_BOLD
    }

    fun setContent(
        image: Bitmap?,
        boxes: List<Pair<Int, BoundingBox>>,
        selectedId: Int?,
    ) {
        this.bitmap = if (image?.isRecycled == true) null else image
        this.boxes = boxes
        this.selectedId = selectedId
        invalidate()
    }

    fun setLines(lines: List<OcrLine>) {
        this.lines = lines
        selectionController.setLines(lines)
        invalidate()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.action == MotionEvent.ACTION_UP) {
            val t = transform
            val image = bitmap
            if (t != null && image != null && !image.isRecycled) {
                val word = selectionController.wordAt(event.x, event.y, t)
                if (word == null) {
                    onEmptyTap?.invoke()
                } else {
                    val current = selectedWord
                    if (current != null && current.text == word.text && current.bbox == word.bbox) {
                        selectionController.lineAt(event.x, event.y, t)?.let { line ->
                            onWordTap?.invoke(OcrWord(line.text, line.confidence, line.bbox))
                        }
                    } else {
                        onWordTap?.invoke(word)
                    }
                }
            }
        }
        return true
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val image = bitmap ?: return
        if (image.isRecycled) {
            bitmap = null
            return
        }
        if (image.width <= 0 || image.height <= 0 || width <= 0 || height <= 0) return

        val t = CoordinateMapper.fitTransform(image.width, image.height, width, height)
        transform = t
        val scale = t.scale
        val left = t.dx
        val top = t.dy
        val drawWidth = image.width * scale
        val drawHeight = image.height * scale
        imageRect.set(left, top, left + drawWidth, top + drawHeight)
        canvas.drawBitmap(image, null, imageRect, bitmapPaint)

        for ((index, pair) in boxes.withIndex()) {
            val box = pair.second
            boxRect.set(
                imageRect.left + box.left * scale,
                imageRect.top + box.top * scale,
                imageRect.left + box.right * scale,
                imageRect.top + box.bottom * scale,
            )
            boxRect.inset(-framePadding, -framePadding)
            if (pair.first == selectedId) {
                canvas.drawRect(boxRect, selectedFillPaint)
            }
            canvas.drawRect(boxRect, boxPaint)
            drawIndex(canvas, index + 1, boxRect)
        }

        selectedWord?.let { word ->
            val mapped = t.mapBox(word.bbox)
            boxRect.set(mapped.left, mapped.top, mapped.right, mapped.bottom)
            boxRect.inset(-framePadding, -framePadding)
            canvas.drawRect(boxRect, selectedFillPaint)
            canvas.drawRect(boxRect, boxPaint)
        }
    }

    private fun drawIndex(canvas: Canvas, index: Int, rect: RectF) {
        val radius = 9f * density
        val margin = 2f * density
        val cx = min(max(rect.left + radius + margin, radius), width - radius)
        val cy = min(max(rect.top + radius + margin, radius), height - radius)
        canvas.drawCircle(cx, cy, radius, labelBackgroundPaint)
        val baseline = cy - (labelTextPaint.descent() + labelTextPaint.ascent()) / 2f
        canvas.drawText(index.toString(), cx, baseline, labelTextPaint)
    }
}
