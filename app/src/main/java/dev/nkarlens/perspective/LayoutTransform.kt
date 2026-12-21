package dev.nkarlens.perspective

import dev.nkarlens.ocr.BoundingBox
import dev.nkarlens.ocr.TextComponent

data class RotatedLayout(val boxes: List<BoundingBox>, val components: List<TextComponent>)

object LayoutTransform {
    fun rotate(
        boxes: List<BoundingBox>,
        components: List<TextComponent>,
        imageW: Int,
        imageH: Int,
        degrees: Int,
    ): RotatedLayout {
        if (degrees != 0 && degrees != 90 && degrees != 180 && degrees != 270) {
            throw IllegalArgumentException("Unsupported rotation: $degrees")
        }
        val outBoxes = boxes.map { box ->
            when (degrees) {
                0 -> box
                90 -> BoundingBox(imageH - box.bottom, box.left, imageH - box.top, box.right)
                180 -> BoundingBox(imageW - box.right, imageH - box.bottom, imageW - box.left, imageH - box.top)
                270 -> BoundingBox(box.top, imageW - box.right, box.bottom, imageW - box.left)
                else -> throw IllegalArgumentException("Unsupported rotation: $degrees")
            }
        }
        val outComponents = components.map { c ->
            val b = c.bbox
            val newBox = when (degrees) {
                0 -> b
                90 -> BoundingBox(imageH - b.bottom, b.left, imageH - b.top, b.right)
                180 -> BoundingBox(imageW - b.right, imageH - b.bottom, imageW - b.left, imageH - b.top)
                270 -> BoundingBox(b.top, imageW - b.right, b.bottom, imageW - b.left)
                else -> throw IllegalArgumentException("Unsupported rotation: $degrees")
            }
            val pts = FloatArray(c.points.size)
            var i = 0
            while (i + 1 < c.points.size) {
                val x = c.points[i]
                val y = c.points[i + 1]
                when (degrees) {
                    0 -> { pts[i] = x; pts[i + 1] = y }
                    90 -> { pts[i] = imageH - y; pts[i + 1] = x }
                    180 -> { pts[i] = imageW - x; pts[i + 1] = imageH - y }
                    270 -> { pts[i] = y; pts[i + 1] = imageW - x }
                    else -> throw IllegalArgumentException("Unsupported rotation: $degrees")
                }
                i += 2
            }
            TextComponent(newBox, pts, c.area, c.meanProb)
        }
        return RotatedLayout(outBoxes, outComponents)
    }
}
