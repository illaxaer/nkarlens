package dev.nkarlens.domain

import dev.nkarlens.perspective.Pt
import dev.nkarlens.perspective.QuadMath

/** Pure state of the in-Full perspective editor sub-mode. */
data class AlignmentState(
    val active: Boolean = false,
    val applied: Boolean = false,
    val quad: List<Pt> = emptyList(),
    val valid: Boolean = true,
    val autoSuggested: Boolean = false,
    val suggesting: Boolean = false,
    val manualEdited: Boolean = false,
    val busy: Boolean = false,
)

object PerspectiveAlignment {
    fun start(
        applied: Boolean,
        appliedQuad: List<Pt>?,
        imageW: Int,
        imageH: Int,
    ): AlignmentState {
        val quad = if (applied && appliedQuad != null && appliedQuad.size == 4) {
            appliedQuad
        } else {
            defaultQuad(imageW, imageH)
        }
        return AlignmentState(
            active = true,
            applied = applied && appliedQuad != null,
            quad = quad,
            valid = QuadMath.isValidQuad(quad, imageW, imageH),
            autoSuggested = false,
            suggesting = false,
            manualEdited = false,
        )
    }

    fun defaultQuad(imageW: Int, imageH: Int): List<Pt> {
        val l = imageW * 0.08
        val t = imageH * 0.08
        val r = imageW * 0.92
        val b = imageH * 0.92
        return listOf(Pt(l, t), Pt(r, t), Pt(r, b), Pt(l, b))
    }

    /** Moves corner [index] clamped to the image; keeps handle order stable while dragging. */
    fun moveCorner(
        state: AlignmentState,
        index: Int,
        x: Double,
        y: Double,
        imageW: Int,
        imageH: Int,
    ): AlignmentState {
        if (!state.active || state.busy || state.quad.size != 4 || index !in 0..3) return state
        val q = state.quad.toMutableList()
        q[index] = Pt(x.coerceIn(0.0, imageW.toDouble()), y.coerceIn(0.0, imageH.toDouble()))
        return state.copy(
            quad = q,
            valid = QuadMath.isValidQuad(q, imageW, imageH),
            autoSuggested = false,
            suggesting = false,
            manualEdited = true,
        )
    }

    /** Reopens the editor with the quad captured before a pending Apply was cancelled. */
    fun resumePending(state: AlignmentState, imageW: Int, imageH: Int): AlignmentState? {
        if (state.quad.size != 4 || !QuadMath.isValidQuad(state.quad, imageW, imageH)) return null
        return state.copy(
            active = true,
            valid = true,
            suggesting = false,
            busy = false,
        )
    }

    /** Clears in-flight flags after a lost bitmap lease without losing the pending quad. */
    fun clearBusy(state: AlignmentState): AlignmentState = state.copy(
        active = false,
        suggesting = false,
        busy = false,
    )

    fun withSuggestion(
        state: AlignmentState,
        quad: List<Pt>?,
        imageW: Int,
        imageH: Int,
    ): AlignmentState {
        if (!state.active || state.autoSuggested || state.manualEdited) return state
        if (quad == null || quad.size != 4 || !QuadMath.isValidQuad(quad, imageW, imageH)) {
            return state.copy(suggesting = false)
        }
        return state.copy(
            quad = QuadMath.orderQuad(quad),
            valid = true,
            autoSuggested = true,
            suggesting = false,
        )
    }
}
