package dev.nkarlens.ocr.paddle

import dev.nkarlens.ocr.BoundingBox
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

object DetPostprocess {

    const val THRESHOLD = 0.3f
    const val BOX_THRESH = 0.6f
    const val UNCLIP = 1.5f
    const val MAX_CANDIDATES = 1000

    // Per-component statistics accumulated during BFS instead of materialized
    // pixel lists: a dense 2000x1152 page used to box tens of MB of Pair
    // coordinates per frame into ArrayDeque + MutableList.
    private class Component(
        val size: Int,
        val minX: Int,
        val maxX: Int,
        val minY: Int,
        val maxY: Int,
        val sum: Double,
    )

    fun process(probMap: FloatArray, mapWidth: Int, mapHeight: Int, imageWidth: Int, imageHeight: Int): List<BoundingBox> {
        if (mapWidth <= 0 || mapHeight <= 0) return emptyList()
        if (probMap.size < mapWidth * mapHeight) return emptyList()

        val mask = BooleanArray(mapWidth * mapHeight) { probMap[it] > THRESHOLD }
        if (!mask.any()) return emptyList()

        // dilation 2x2 shift-OR
        val dilated = mask.copyOf()
        for (y in 0 until mapHeight - 1) {
            for (x in 0 until mapWidth) {
                if (mask[(y + 1) * mapWidth + x]) dilated[y * mapWidth + x] = true
            }
        }
        for (y in 0 until mapHeight) {
            for (x in 0 until mapWidth - 1) {
                if (mask[y * mapWidth + (x + 1)]) dilated[y * mapWidth + x] = true
            }
        }
        for (y in 0 until mapHeight - 1) {
            for (x in 0 until mapWidth - 1) {
                if (mask[(y + 1) * mapWidth + (x + 1)]) dilated[y * mapWidth + x] = true
            }
        }

        // BFS 8-connected components on dilated, row-major scan. FIFO order is
        // kept (same pop order as the old ArrayDeque), so the accumulated sums
        // add probMap values in the same sequence as before.
        val visited = BooleanArray(mapWidth * mapHeight)
        val components = mutableListOf<Component>()
        var queue = IntArray(64)
        var head = 0
        var count = 0
        for (sy in 0 until mapHeight) {
            for (sx in 0 until mapWidth) {
                val sidx = sy * mapWidth + sx
                if (!dilated[sidx] || visited[sidx]) continue
                visited[sidx] = true
                if (count == queue.size) {
                    queue = queue.copyOf(queue.size * 2)
                    head = 0
                }
                queue[(head + count) % queue.size] = sidx
                count++
                var size = 0
                var minX = sx
                var maxX = sx
                var minY = sy
                var maxY = sy
                var sum = 0.0
                while (count > 0) {
                    val idx = queue[head]
                    head = (head + 1) % queue.size
                    count--
                    val y = idx / mapWidth
                    val x = idx - y * mapWidth
                    size++
                    if (x < minX) minX = x
                    if (x > maxX) maxX = x
                    if (y < minY) minY = y
                    if (y > maxY) maxY = y
                    sum += probMap[idx]
                    for (dy in -1..1) for (dx in -1..1) {
                        if (dy == 0 && dx == 0) continue
                        val ny = y + dy
                        val nx = x + dx
                        if (ny < 0 || ny >= mapHeight || nx < 0 || nx >= mapWidth) continue
                        val nidx = ny * mapWidth + nx
                        if (!dilated[nidx] || visited[nidx]) continue
                        visited[nidx] = true
                        if (count == queue.size) {
                            val newQueue = IntArray(queue.size * 2)
                            for (i in 0 until count) newQueue[i] = queue[(head + i) % queue.size]
                            queue = newQueue
                            head = 0
                        }
                        queue[(head + count) % queue.size] = nidx
                        count++
                    }
                }
                components.add(Component(size, minX, maxX, minY, maxY, sum))
            }
        }

        components.sortByDescending { it.size }
        val capped = components.take(MAX_CANDIDATES)

        val boxes = mutableListOf<BoundingBox>()
        for (comp in capped) {
            val width = comp.maxX - comp.minX + 1
            val height = comp.maxY - comp.minY + 1

            // Documented ruling (see docs/testing/e2e-matched-reference.md):
            // the score is the mean over the COMPONENT's pixels after dilation,
            // not over the axis-aligned bbox; the desktop reference does the
            // same and the bbox variant would drop real date lines.
            val mean = comp.sum / comp.size
            if (mean < BOX_THRESH) continue

            val distance = UNCLIP * (width * height).toDouble() / (2.0 * (width + height))
            val leftD = comp.minX - distance
            val topD = comp.minY - distance
            val rightD = comp.maxX + distance
            val bottomD = comp.maxY + distance

            var left = iround(leftD * imageWidth.toDouble() / mapWidth)
            var right = iround(rightD * imageWidth.toDouble() / mapWidth)
            var top = iround(topD * imageHeight.toDouble() / mapHeight)
            var bottom = iround(bottomD * imageHeight.toDouble() / mapHeight)

            left = max(0, min(imageWidth, left))
            right = max(0, min(imageWidth, right))
            top = max(0, min(imageHeight, top))
            bottom = max(0, min(imageHeight, bottom))
            if (right <= left || bottom <= top) continue
            boxes.add(BoundingBox(left, top, right, bottom))
        }
        return boxes
    }

    private fun iround(value: Double): Int =
        if (value >= 0) floor(value + 0.5).toInt() else -floor(-value + 0.5).toInt()
}
