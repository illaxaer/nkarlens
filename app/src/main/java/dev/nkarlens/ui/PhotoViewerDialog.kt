package dev.nkarlens.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.util.AttributeSet
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import androidx.appcompat.app.AppCompatDialog
import androidx.core.content.ContextCompat
import dev.nkarlens.R
import dev.nkarlens.ocr.BoundingBox

/**
 * Full-screen, pinch-zoomable image. The image starts fitted and centred; pinch
 * zooms around the gesture focus and one-finger drag pans within the clamped
 * bounds from [ZoomMath].
 *
 * OCR boxes use the same visual language as the frame editor and the main
 * preview. Tapping a box reports the block id so the caller can select the
 * matching card.
 */
class ZoomImageView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : View(context, attrs, defStyleAttr) {

    private val density = resources.displayMetrics.density
    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val boxPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2f * density
        color = ContextCompat.getColor(context, R.color.nkarlens_blue)
    }
    private val selectedFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = 0x332F6FED
    }
    private val numberBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = ContextCompat.getColor(context, R.color.nkarlens_blue)
    }
    private val numberTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 11f * density
        textAlign = Paint.Align.CENTER
        typeface = Typeface.DEFAULT_BOLD
    }

    private var bitmap: Bitmap? = null
    private var state: ZoomState? = null
    private var boxes: List<Pair<Int, BoundingBox>> = emptyList()
    private var selectedId: Int? = null

    var onBlockTap: ((Int?) -> Unit)? = null

    private val scaleDetector = ScaleGestureDetector(
        context,
        object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(detector: ScaleGestureDetector): Boolean {
                val image = bitmap ?: return false
                val current = state ?: return false
                if (width <= 0 || height <= 0) return false
                state = ZoomMath.zoom(
                    state = current,
                    factor = detector.scaleFactor,
                    focusX = detector.focusX,
                    focusY = detector.focusY,
                    imageW = image.width,
                    imageH = image.height,
                    viewW = width,
                    viewH = height,
                )
                invalidate()
                return true
            }
        },
    )

    private val gestureDetector = GestureDetector(
        context,
        object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent): Boolean = true

            override fun onSingleTapUp(e: MotionEvent): Boolean {
                val image = bitmap ?: return false
                val current = state ?: return false
                if (width <= 0 || height <= 0) return false
                val (ix, iy) = current.unmapPoint(e.x, e.y)
                val hit = BlockHitTester.blockAt(boxes, ix, iy)
                if (hit != null) onBlockTap?.invoke(hit)
                return hit != null
            }

            override fun onScroll(
                e1: MotionEvent?,
                e2: MotionEvent,
                distanceX: Float,
                distanceY: Float,
            ): Boolean {
                // While pinching, ScaleGestureDetector owns the gesture: panning
                // from the moving fingers would fight the focus-point zoom.
                if (e2.pointerCount > 1 || scaleDetector.isInProgress) return false
                val image = bitmap ?: return false
                val current = state ?: return false
                if (width <= 0 || height <= 0) return false
                state = ZoomMath.pan(
                    state = current,
                    dx = -distanceX,
                    dy = -distanceY,
                    imageW = image.width,
                    imageH = image.height,
                    viewW = width,
                    viewH = height,
                )
                invalidate()
                return true
            }
        },
    )

    /** Sets the image to show. The bitmap stays owned by the caller. */
    fun setBitmap(bitmap: Bitmap) {
        this.bitmap = bitmap
        state = if (width > 0 && height > 0) {
            ZoomMath.fit(bitmap.width, bitmap.height, width, height)
        } else {
            null
        }
        invalidate()
    }

    fun setBlocks(boxes: List<Pair<Int, BoundingBox>>, selectedId: Int?) {
        this.boxes = boxes
        this.selectedId = selectedId
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        val image = bitmap ?: return
        if (w > 0 && h > 0) {
            state = ZoomMath.fit(image.width, image.height, w, h)
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawColor(Color.BLACK)
        val image = bitmap ?: return
        if (image.isRecycled || width <= 0 || height <= 0) return
        val current = state ?: ZoomMath.fit(image.width, image.height, width, height).also {
            state = it
        }
        canvas.save()
        canvas.translate(current.dx, current.dy)
        canvas.scale(current.scale, current.scale)
        canvas.drawBitmap(image, 0f, 0f, bitmapPaint)
        canvas.restore()

        for ((index, pair) in boxes.withIndex()) {
            val box = pair.second
            val left = current.mapPoint(box.left.toFloat(), box.top.toFloat()).first
            val top = current.mapPoint(box.left.toFloat(), box.top.toFloat()).second
            val right = current.mapPoint(box.right.toFloat(), box.bottom.toFloat()).first
            val bottom = current.mapPoint(box.right.toFloat(), box.bottom.toFloat()).second
            val rect = RectF(left, top, right, bottom)
            if (rect.right < 0f || rect.left > width || rect.bottom < 0f || rect.top > height) {
                continue
            }
            if (pair.first == selectedId) {
                canvas.drawRect(rect, selectedFillPaint)
            }
            canvas.drawRect(rect, boxPaint)
            drawIndex(canvas, index + 1, rect)
        }
    }

    private fun drawIndex(canvas: Canvas, index: Int, rect: RectF) {
        val radius = 9f * density
        val margin = 2f * density
        val cx = rect.left + radius + margin
        val cy = rect.top + radius + margin
        if (cx - radius < 0f || cy - radius < 0f || cx + radius > width || cy + radius > height) {
            return
        }
        canvas.drawCircle(cx, cy, radius, numberBgPaint)
        val baseline = cy - (numberTextPaint.descent() + numberTextPaint.ascent()) / 2f
        canvas.drawText(index.toString(), cx, baseline, numberTextPaint)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        scaleDetector.onTouchEvent(event)
        gestureDetector.onTouchEvent(event)
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            parent?.requestDisallowInterceptTouchEvent(true)
        }
        return true
    }
}

/** Full-screen photo preview opened from the list screen's photo card. */
class PhotoViewerDialog private constructor(
    context: Context,
    private val bitmap: Bitmap,
    private val boxes: List<Pair<Int, BoundingBox>>,
    private val selectedId: Int?,
    private val onBlockTap: ((Int?) -> Unit)?,
) : AppCompatDialog(context, R.style.Theme_Nkarlens_PhotoViewer) {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.dialog_photo_viewer)
        requireNotNull(findViewById<ZoomImageView>(R.id.zoomImage)).apply {
            setBitmap(bitmap)
            setBlocks(boxes, selectedId)
            onBlockTap = { id ->
                this@PhotoViewerDialog.onBlockTap?.invoke(id)
                dismiss()
            }
        }
        requireNotNull(findViewById<ImageButton>(R.id.closeViewer)).setOnClickListener { dismiss() }
        window?.apply {
            setLayout(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
            setBackgroundDrawable(ColorDrawable(Color.BLACK))
        }
    }

    companion object {
        fun show(
            context: Context,
            bitmap: Bitmap,
            boxes: List<Pair<Int, BoundingBox>> = emptyList(),
            selectedId: Int? = null,
            onBlockTap: ((Int?) -> Unit)? = null,
        ) {
            PhotoViewerDialog(context, bitmap, boxes, selectedId, onBlockTap).show()
        }
    }
}
