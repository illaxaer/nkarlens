package dev.nkarlens.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import dev.nkarlens.R
import dev.nkarlens.domain.Drag
import dev.nkarlens.domain.EditEvent
import dev.nkarlens.domain.FrameEditSession
import dev.nkarlens.domain.FrameEditState
import dev.nkarlens.ocr.BoundingBox

/**
 * Fullscreen frame-composition editor (v1.4). Draws the already-rotated
 * photo with the session line pool and selector frames, and converts
 * view touches into image-space [EditEvent]s for the ViewModel.
 *
 * All gesture logic lives in the pure [FrameEditSession]; this view only
 * maps coordinates and paints (design Rulings 3-4: frame rect is raw
 * during a drag, union of member boxes at rest; the bitmap and the frame
 * coordinates share one space, so no CoordinateMapper round-trip is
 * needed for anything but view->image touch mapping).
 */
class EditFramesView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {

    /** Touch callback in image coordinates; wired to [NkarlensViewModel.editTouch]. */
    var onEditEvent: ((EditEvent) -> Unit)? = null

    private var session = FrameEditState()
    private var bitmap: Bitmap? = null
    private var activePointerId = MotionEvent.INVALID_POINTER_ID
    private var transform: Transform? = null

    private val imageRect = RectF()
    private val rect = RectF()
    private val handleRect = RectF()
    private val density = resources.displayMetrics.density

    private val bitmapPaint = Paint(Paint.FILTER_BITMAP_FLAG)

    private val linePaint = Paint().apply {
        style = Paint.Style.STROKE
        strokeWidth = 1f * density
        color = 0x66000000
    }

    private val memberFillPaint = Paint().apply {
        style = Paint.Style.FILL
        color = 0x332F6FED
    }

    private val framePaint = Paint().apply {
        style = Paint.Style.STROKE
        strokeWidth = 2f * density
        color = Color.rgb(0x2F, 0x6F, 0xED)
    }

    private val frameDragPaint = Paint().apply {
        style = Paint.Style.STROKE
        strokeWidth = 2f * density
        color = Color.argb(0xAA, 0x2F, 0x6F, 0xED)
    }

    private val dashedPaint = Paint().apply {
        style = Paint.Style.STROKE
        strokeWidth = 2f * density
        color = Color.rgb(0x2F, 0x6F, 0xED)
        pathEffect = DashPathEffect(floatArrayOf(8f * density, 4f * density), 0f)
    }

    private val handlePaint = Paint().apply {
        style = Paint.Style.FILL
        color = Color.rgb(0x2F, 0x6F, 0xED)
    }

    private val busyPaint = Paint().apply {
        style = Paint.Style.FILL
        textSize = 14f * density
        color = Color.rgb(0x2F, 0x6F, 0xED)
        isFakeBoldText = true
    }

    fun setSession(state: FrameEditState, image: Bitmap?) {
        session = state
        bitmap = image
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val image = bitmap
        if (image == null || image.isRecycled || !session.active) return
        if (image.width <= 0 || image.height <= 0 || width <= 0 || height <= 0) return

        val t = CoordinateMapper.fitTransform(image.width, image.height, width, height)
        transform = t
        val scale = t.scale
        imageRect.set(t.dx, t.dy, t.dx + image.width * scale, t.dy + image.height * scale)
        canvas.drawBitmap(image, null, imageRect, bitmapPaint)

        // Line pool: faint boxes so the user sees what can be bucketed.
        // Device finding 3/4: lines already claimed by a frame are not pool
        // noise — draw only the free lines.
        val claimed = session.frames
            .flatMap { FrameEditSession.memberLines(session, it.id) }
            .toSet()
        for (line in session.lines) {
            if (line in claimed) continue
            setRect(line.bbox, scale)
            canvas.drawRect(rect, linePaint)
        }

        // Selected frame members: highlight fill under the strokes.
        val selectedId = session.selectedFrameId
        if (selectedId != null) {
            for (line in FrameEditSession.memberLines(session, selectedId)) {
                setRect(line.bbox, scale)
                canvas.drawRect(rect, memberFillPaint)
            }
        }

        for (frame in session.frames) {
            val members = FrameEditSession.memberLines(session, frame.id)
            val display: BoundingBox = if (frame.forcedLines != null || dragging(frame.id) || members.isEmpty()) {
                // Raw selector rect while a gesture owns the frame (Ruling 4);
                // an empty frame has no union to snap to (dashed); a forced
                // (re-recognized) frame keeps the user-drawn rect — it is the
                // truth for that region, not the union of fresh lines
                // (device finding 3).
                frame.rect
            } else {
                members.fold(members[0].bbox) { acc, line -> acc.union(line.bbox) }
            }
            setRect(display, scale)
            canvas.drawRect(rect, when {
                members.isEmpty() -> dashedPaint
                dragging(frame.id) -> frameDragPaint
                else -> framePaint
            })
            if (frame.id == selectedId) {
                drawHandles(canvas)
            }
            if (frame.id == session.busyFrameId) {
                canvas.drawText(
                    context.getString(R.string.edit_busy),
                    rect.left + 4f * density,
                    rect.top + 16f * density,
                    busyPaint,
                )
            }
        }

        // Final review I4: live preview of the frame being created — the
        // rubber rect plus the lines it would capture, before Up commits it.
        val drag = session.drag
        if (drag is Drag.Create) {
            setRect(drag.rect, scale)
            canvas.drawRect(rect, frameDragPaint)
            for (line in session.lines) {
                val cx = line.bbox.centerX
                val cy = line.bbox.centerY
                if (cx >= drag.rect.left && cx < drag.rect.right &&
                    cy >= drag.rect.top && cy < drag.rect.bottom
                ) {
                    setRect(line.bbox, scale)
                    canvas.drawRect(rect, memberFillPaint)
                }
            }
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val t = transform ?: return false
        val onEdit = onEditEvent ?: return false
        if (!session.active) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                activePointerId = event.getPointerId(0)
                val (ix, iy) = t.unmapPoint(event.getX(0), event.getY(0))
                onEdit(EditEvent.Down(ix, iy))
            }
            MotionEvent.ACTION_MOVE -> {
                val index = event.findPointerIndex(activePointerId)
                if (index < 0) return true
                val (ix, iy) = t.unmapPoint(event.getX(index), event.getY(index))
                onEdit(EditEvent.Move(ix, iy))
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                if (event.getPointerId(event.actionIndex) != activePointerId) {
                    return true
                }
                val (ix, iy) = t.unmapPoint(event.getX(event.actionIndex), event.getY(event.actionIndex))
                onEdit(EditEvent.Up(ix, iy))
                activePointerId = MotionEvent.INVALID_POINTER_ID
            }
            MotionEvent.ACTION_CANCEL -> {
                activePointerId = MotionEvent.INVALID_POINTER_ID
                onEdit(EditEvent.Cancel)
            }
            else -> return false
        }
        return true
    }

    private fun setRect(box: BoundingBox, scale: Float) {
        rect.set(
            imageRect.left + box.left * scale,
            imageRect.top + box.top * scale,
            imageRect.left + box.right * scale,
            imageRect.top + box.bottom * scale,
        )
    }

    private fun dragging(frameId: Int): Boolean {
        // Separate branches: Kotlin gives no smart cast on combined
        // `is A, is B` selectors for shared properties.
        return when (val d = session.drag) {
            is Drag.Move -> d.startFrameId == frameId
            is Drag.Resize -> d.startFrameId == frameId
            is Drag.Create -> false
            null -> false
        }
    }

    private fun drawHandles(canvas: Canvas) {
        val half = 9f * density
        handleRect.set(rect.left - half, rect.top - half, rect.left + half, rect.top + half)
        canvas.drawRect(handleRect, handlePaint)
        handleRect.set(rect.right - half, rect.top - half, rect.right + half, rect.top + half)
        canvas.drawRect(handleRect, handlePaint)
        handleRect.set(rect.left - half, rect.bottom - half, rect.left + half, rect.bottom + half)
        canvas.drawRect(handleRect, handlePaint)
        handleRect.set(rect.right - half, rect.bottom - half, rect.right + half, rect.bottom + half)
        canvas.drawRect(handleRect, handlePaint)
    }
}
