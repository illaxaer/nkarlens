package dev.nkarlens.ui

import kotlin.math.min

/**
 * The placement of an image inside a view: view point = image point · [scale] + offset.
 *
 * [dx] and [dy] are the top-left corner of the drawn image in view coordinates.
 */
data class ZoomState(
    val scale: Float,
    val dx: Float,
    val dy: Float,
) {
    /** Maps an image-space point to view space. */
    fun mapPoint(x: Float, y: Float): Pair<Float, Float> = Pair(x * scale + dx, y * scale + dy)

    /** Inverse of [mapPoint]: maps a view-space point back to image space. */
    fun unmapPoint(x: Float, y: Float): Pair<Float, Float> =
        Pair((x - dx) / scale, (y - dy) / scale)
}

/**
 * Pure zoom/pan geometry for the full-screen photo viewer. Kept free of Android
 * classes so the behaviour can be unit-tested on the JVM.
 */
object ZoomMath {

    /** The viewer cannot zoom in more than this multiple of the fit scale. */
    const val MAX_SCALE_MULTIPLIER = 4f

    /** Whole image visible, centred with letterbox bars. */
    fun fit(imageW: Int, imageH: Int, viewW: Int, viewH: Int): ZoomState {
        val scale = min(viewW.toFloat() / imageW, viewH.toFloat() / imageH)
        return ZoomState(
            scale = scale,
            dx = (viewW - imageW * scale) / 2f,
            dy = (viewH - imageH * scale) / 2f,
        )
    }

    /**
     * Multiplies the scale by [factor], clamped to [fit, fit × MAX_SCALE_MULTIPLIER],
     * keeping the image point under ([focusX], [focusY]) fixed on screen.
     */
    fun zoom(
        state: ZoomState,
        factor: Float,
        focusX: Float,
        focusY: Float,
        imageW: Int,
        imageH: Int,
        viewW: Int,
        viewH: Int,
    ): ZoomState {
        val fitScale = fit(imageW, imageH, viewW, viewH).scale
        val newScale = (state.scale * factor)
            .coerceIn(fitScale, fitScale * MAX_SCALE_MULTIPLIER)
        val (focusImageX, focusImageY) = state.unmapPoint(focusX, focusY)
        return clamp(
            ZoomState(
                scale = newScale,
                dx = focusX - focusImageX * newScale,
                dy = focusY - focusImageY * newScale,
            ),
            imageW,
            imageH,
            viewW,
            viewH,
        )
    }

    /** Keeps the initial grab offset between the corner handle and the finger. */
    fun dragPoint(
        handleX: Float,
        handleY: Float,
        touchDownX: Float,
        touchDownY: Float,
        currentX: Float,
        currentY: Float,
    ): Pair<Float, Float> = Pair(
        handleX + (currentX - touchDownX),
        handleY + (currentY - touchDownY),
    )

    /** Moves the image by ([dx], [dy]) and keeps it inside its clamping bounds. */
    fun pan(
        state: ZoomState,
        dx: Float,
        dy: Float,
        imageW: Int,
        imageH: Int,
        viewW: Int,
        viewH: Int,
    ): ZoomState = clamp(
        state.copy(dx = state.dx + dx, dy = state.dy + dy),
        imageW,
        imageH,
        viewW,
        viewH,
    )

    /**
     * Centres an axis when the scaled image is smaller than the view; otherwise
     * keeps its offset in `[view - image * scale, 0]` so no blank gap is shown.
     */
    private fun clamp(
        state: ZoomState,
        imageW: Int,
        imageH: Int,
        viewW: Int,
        viewH: Int,
    ): ZoomState {
        val scaledW = imageW * state.scale
        val scaledH = imageH * state.scale
        val dx = if (scaledW <= viewW) {
            (viewW - scaledW) / 2f
        } else {
            state.dx.coerceIn(viewW - scaledW, 0f)
        }
        val dy = if (scaledH <= viewH) {
            (viewH - scaledH) / 2f
        } else {
            state.dy.coerceIn(viewH - scaledH, 0f)
        }
        return state.copy(dx = dx, dy = dy)
    }
}
