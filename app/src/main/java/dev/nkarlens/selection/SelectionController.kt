package dev.nkarlens.selection

import dev.nkarlens.ocr.BoundingBox
import dev.nkarlens.ocr.OcrLine
import dev.nkarlens.ocr.OcrWord
import dev.nkarlens.ui.Transform

class SelectionController {

    private var lines: List<OcrLine> = emptyList()

    fun setLines(lines: List<OcrLine>) {
        this.lines = lines
    }

    fun wordAt(x: Float, y: Float, t: Transform): OcrWord? {
        if (lines.isEmpty()) return null
        val (ix, iy) = t.unmapPoint(x, y)
        // 1. inside-box containment wins.
        val containing = lines.flatMap { it.words }
            .filter { contains(it.bbox, ix, iy) }
        if (containing.isNotEmpty()) {
            return containing.minByOrNull { centerDistance(it.bbox, ix, iy) }
        }
        // 2. else nearest line by center distance, then nearest word horizontally.
        val line = lineAt(x, y, t) ?: return null
        if (line.words.isEmpty()) return null
        return line.words.minByOrNull { word ->
            horizontalDistance(word.bbox, ix)
        }
    }

    fun lineAt(x: Float, y: Float, t: Transform): OcrLine? {
        if (lines.isEmpty()) return null
        val (ix, iy) = t.unmapPoint(x, y)
        // 1. inside-box containment.
        lines.firstOrNull { contains(it.bbox, ix, iy) }?.let { return it }
        // 2. nearest by center distance, gated by horizontal overlap + distance threshold.
        val candidates = lines.filter { horizontalOverlapWithPoint(it.bbox, ix) }
        if (candidates.isEmpty()) return null
        val nearest = candidates.minByOrNull { centerDistance(it.bbox, ix, iy) } ?: return null
        val maxHeight = lines.maxOfOrNull { it.bbox.height } ?: nearest.bbox.height
        val threshold = (maxOf(nearest.bbox.height, maxHeight) * 2f).coerceAtLeast(1f)
        if (centerDistance(nearest.bbox, ix, iy) > threshold) return null
        return nearest
    }

    private fun contains(box: BoundingBox, ix: Float, iy: Float): Boolean =
        ix >= box.left && ix <= box.right && iy >= box.top && iy <= box.bottom

    private fun centerDistance(box: BoundingBox, ix: Float, iy: Float): Float {
        val dx = box.centerX.toFloat() - ix
        val dy = box.centerY.toFloat() - iy
        return kotlin.math.sqrt(dx * dx + dy * dy)
    }

    private fun horizontalDistance(box: BoundingBox, ix: Float): Float = when {
        ix < box.left -> (box.left - ix).toFloat()
        ix > box.right -> (ix - box.right).toFloat()
        else -> 0f
    }

    private fun horizontalOverlapWithPoint(box: BoundingBox, ix: Float): Boolean {
        // Treat the tap as a vertical sliver; overlap ratio > 0.5 means the point lies
        // inside the box's horizontal span.
        return ix >= box.left && ix <= box.right
    }
}
