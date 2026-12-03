package dev.nkarlens.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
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
import dev.nkarlens.R

/**
 * Full-screen, pinch-zoomable image. The image starts fitted and centred; pinch
 * zooms around the gesture focus and one-finger drag pans within the clamped
 * bounds from [ZoomMath].
 */
class ZoomImageView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : View(context, attrs, defStyleAttr) {

    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private var bitmap: Bitmap? = null
    private var state: ZoomState? = null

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
) : AppCompatDialog(context, R.style.Theme_Nkarlens_PhotoViewer) {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.dialog_photo_viewer)
        requireNotNull(findViewById<ZoomImageView>(R.id.zoomImage)).setBitmap(bitmap)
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
        fun show(context: Context, bitmap: Bitmap) {
            PhotoViewerDialog(context, bitmap).show()
        }
    }
}
