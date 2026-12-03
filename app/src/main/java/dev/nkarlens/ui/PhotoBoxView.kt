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

/**
 * Draws the photo and static OCR boxes. The image is cover-fit to the top of the view (width/height
 * cropped from the bottom); boxes are mapped from OCR pixel coordinates to the drawn rectangle.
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

    var onBlockTap: ((Int?) -> Unit)? = null

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_UP) {
            val listener = onBlockTap
            if (listener != null) {
                val t = transform
                if (t == null || bitmap == null) {
                    listener.invoke(null)
                } else {
                    val (ix, iy) = t.unmapPoint(event.x, event.y)
                    listener.invoke(BlockHitTester.blockAt(boxes, ix, iy))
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

        val t = CoordinateMapper.coverTopTransform(image.width, image.height, width, height)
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

    }

    private fun drawIndex(canvas: Canvas, index: Int, rect: RectF) {
        val radius = 9f * density
        val margin = 2f * density
        // The number belongs to the frame. If the frame's top-left corner is
        // outside the visible photo, do not clamp a detached number to the
        // screen edge; skip it together with the invisible frame.
        if (rect.right < 0f || rect.left > width || rect.bottom < 0f || rect.top > height) return
        val cx = rect.left + radius + margin
        val cy = rect.top + radius + margin
        if (cx - radius < 0f || cy - radius < 0f || cx + radius > width || cy + radius > height) return
        canvas.drawCircle(cx, cy, radius, labelBackgroundPaint)
        val baseline = cy - (labelTextPaint.descent() + labelTextPaint.ascent()) / 2f
        canvas.drawText(index.toString(), cx, baseline, labelTextPaint)
    }
}
