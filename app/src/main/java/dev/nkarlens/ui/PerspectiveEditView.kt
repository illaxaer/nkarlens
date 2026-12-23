package dev.nkarlens.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import androidx.core.content.ContextCompat
import dev.nkarlens.R
import dev.nkarlens.perspective.Pt
import kotlin.math.hypot

/**
 * In-Full perspective editor: draws the original oriented photo, a 4-corner
 * quadrilateral and dimmed background. Corner drag / one-finger pan / pinch
 * zoom all share the pure [ZoomMath] geometry. Only maps touches + paints;
 * quad state lives in the ViewModel.
 */
class PerspectiveEditView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : View(context, attrs, defStyleAttr) {

    private val density = resources.displayMetrics.density
    private val cornerRadius = 11f * density
    private val touchRadius = 28f * density

    private var bitmap: Bitmap? = null
    private var corners: List<Pt> = emptyList()
    private var zoom: ZoomState? = null
    private var lastBitmap: Bitmap? = null

    private var activeCorner = -1
    private var panning = false
    private var lastX = 0f
    private var lastY = 0f
    private var lastPinchDistance = 0f
    private var lastPinchMidX = 0f
    private var lastPinchMidY = 0f
    private var dragHandleX = 0f
    private var dragHandleY = 0f
    private var activePointerId = MotionEvent.INVALID_POINTER_ID

    /** Called with new corner coordinates in image space while dragging. */
    var onCornerMoved: ((index: Int, x: Double, y: Double) -> Unit)? = null

    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val dimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.argb(125, 0, 0, 0)
        pathEffect = null
    }
    private val outlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2.5f * density
        color = Color.WHITE
    }
    private val accentPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2.5f * density
        color = ContextCompat.getColor(context, R.color.nkarlens_blue)
    }
    private val handlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = ContextCompat.getColor(context, R.color.nkarlens_blue)
    }
    private val handleStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2f * density
        color = Color.WHITE
    }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textAlign = Paint.Align.CENTER
        textSize = 11f * density
        typeface = Typeface.DEFAULT_BOLD
    }

    private val imageRect = RectF()
    private val maskPath = Path()
    private val quadPath = Path()

    fun setContent(image: Bitmap?, quad: List<Pt>) {
        val safe = if (image?.isRecycled == true) null else image
        if (safe !== lastBitmap) {
            lastBitmap = safe
            zoom = null
        }
        bitmap = safe
        corners = quad
        invalidate()
    }

    fun resetView() {
        zoom = null
        invalidate()
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        zoom = null
    }

    private fun currentZoom(image: Bitmap): ZoomState {
        val existing = zoom
        if (existing != null) return existing
        val fit = ZoomMath.fit(image.width, image.height, width.coerceAtLeast(1), height.coerceAtLeast(1))
        zoom = fit
        return fit
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val image = bitmap ?: return
        if (image.isRecycled || image.width <= 0 || image.height <= 0) return
        if (width <= 0 || height <= 0) return
        val z = currentZoom(image)
        val left = z.dx
        val top = z.dy
        val drawW = image.width * z.scale
        val drawH = image.height * z.scale
        imageRect.set(left, top, left + drawW, top + drawH)
        canvas.drawBitmap(image, null, imageRect, bitmapPaint)

        if (corners.size != 4) return
        val pts = corners.map { z.mapPoint(it.x.toFloat(), it.y.toFloat()) }

        // Dim everything outside the selected quadrilateral.
        maskPath.reset()
        maskPath.fillType = Path.FillType.EVEN_ODD
        maskPath.addRect(imageRect, Path.Direction.CW)
        maskPath.moveTo(pts[0].first, pts[0].second)
        for (i in 1..3) maskPath.lineTo(pts[i].first, pts[i].second)
        maskPath.close()
        canvas.drawPath(maskPath, dimPaint)

        quadPath.reset()
        quadPath.moveTo(pts[0].first, pts[0].second)
        for (i in 1..3) quadPath.lineTo(pts[i].first, pts[i].second)
        quadPath.close()
        canvas.drawPath(quadPath, accentPaint)
        canvas.drawPath(quadPath, outlinePaint)

        for (i in pts.indices) {
            val (x, y) = pts[i]
            val radius = if (i == activeCorner) cornerRadius * 1.25f else cornerRadius
            canvas.drawCircle(x, y, radius, handlePaint)
            canvas.drawCircle(x, y, radius, handleStrokePaint)
            val baseline = y - (labelPaint.descent() + labelPaint.ascent()) / 2f
            canvas.drawText((i + 1).toString(), x, baseline, labelPaint)
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val image = bitmap ?: return false
        if (corners.size != 4 || width <= 0 || height <= 0) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val z = currentZoom(image)
                activePointerId = event.getPointerId(0)
                lastX = event.x
                lastY = event.y
                val handlePoints = ptsView(z)
                activeCorner = nearestCorner(handlePoints, event.x, event.y)
                panning = activeCorner < 0
                if (activeCorner >= 0) {
                    // Keep the grab offset from the handle so the corner does not
                    // jump under the finger when the touch starts off-center.
                    dragHandleX = handlePoints[activeCorner].first
                    dragHandleY = handlePoints[activeCorner].second
                }
                invalidate()
                parent?.requestDisallowInterceptTouchEvent(true)
                return true
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                activeCorner = -1
                panning = false
                if (event.pointerCount >= 2) {
                    lastPinchDistance = distanceBetween(event, 0, 1)
                    lastPinchMidX = (event.getX(0) + event.getX(1)) / 2f
                    lastPinchMidY = (event.getY(0) + event.getY(1)) / 2f
                }
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val z = currentZoom(image)
                if (event.pointerCount >= 2) {
                    val dist = distanceBetween(event, 0, 1)
                    val midX = (event.getX(0) + event.getX(1)) / 2f
                    val midY = (event.getY(0) + event.getY(1)) / 2f
                    var next = z
                    if (lastPinchDistance > 1f && dist > 1f) {
                        next = ZoomMath.zoom(
                            next,
                            dist / lastPinchDistance,
                            midX, midY,
                            image.width, image.height, width, height,
                        )
                    }
                    if (lastPinchDistance > 0f) {
                        next = ZoomMath.pan(
                            next,
                            midX - lastPinchMidX, midY - lastPinchMidY,
                            image.width, image.height, width, height,
                        )
                    }
                    zoom = next
                    lastPinchDistance = dist
                    lastPinchMidX = midX
                    lastPinchMidY = midY
                    invalidate()
                } else if (activeCorner >= 0) {
                    val (vx, vy) = ZoomMath.dragPoint(
                        dragHandleX, dragHandleY, lastX, lastY, event.x, event.y,
                    )
                    val (ix, iy) = z.unmapPoint(vx, vy)
                    val x = ix.coerceIn(0f, (image.width - 1).toFloat()).toDouble()
                    val y = iy.coerceIn(0f, (image.height - 1).toFloat()).toDouble()
                    val updated = corners.toMutableList()
                    updated[activeCorner] = Pt(x, y)
                    corners = updated
                    onCornerMoved?.invoke(activeCorner, x, y)
                    invalidate()
                } else if (panning) {
                    val dx = event.x - lastX
                    val dy = event.y - lastY
                    zoom = ZoomMath.pan(z, dx, dy, image.width, image.height, width, height)
                    lastX = event.x
                    lastY = event.y
                    invalidate()
                }
                return true
            }
            MotionEvent.ACTION_POINTER_UP -> {
                val actionIndex = event.actionIndex
                val remainingIndex = if (actionIndex == 0) 1 else 0
                if (event.pointerCount > 1) {
                    lastX = event.getX(remainingIndex)
                    lastY = event.getY(remainingIndex)
                }
                panning = activeCorner < 0
                lastPinchDistance = 0f
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                activeCorner = -1
                panning = false
                lastPinchDistance = 0f
                activePointerId = MotionEvent.INVALID_POINTER_ID
                if (event.actionMasked == MotionEvent.ACTION_UP) performClick()
                invalidate()
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun ptsView(z: ZoomState): List<Pair<Float, Float>> =
        corners.map { z.mapPoint(it.x.toFloat(), it.y.toFloat()) }

    private fun nearestCorner(pts: List<Pair<Float, Float>>, x: Float, y: Float): Int {
        var best = -1
        var bestDist = touchRadius
        for (i in pts.indices) {
            val d = hypot(x - pts[i].first, y - pts[i].second)
            if (d <= bestDist) {
                bestDist = d
                best = i
            }
        }
        return best
    }

    private fun distanceBetween(event: MotionEvent, a: Int, b: Int): Float =
        hypot(event.getX(a) - event.getX(b), event.getY(a) - event.getY(b))
}
