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

        // BFS 8-connected components on dilated, row-major scan
        val visited = BooleanArray(mapWidth * mapHeight)
        val components = mutableListOf<MutableList<Pair<Int, Int>>>()
        for (sy in 0 until mapHeight) {
            for (sx in 0 until mapWidth) {
                val sidx = sy * mapWidth + sx
                if (!dilated[sidx] || visited[sidx]) continue
                val comp = mutableListOf<Pair<Int, Int>>()
                val queue = ArrayDeque<Pair<Int, Int>>()
                queue.add(Pair(sy, sx))
                visited[sidx] = true
                while (queue.isNotEmpty()) {
                    val (y, x) = queue.removeFirst()
                    comp.add(Pair(y, x))
                    for (dy in -1..1) for (dx in -1..1) {
                        if (dy == 0 && dx == 0) continue
                        val ny = y + dy
                        val nx = x + dx
                        if (ny < 0 || ny >= mapHeight || nx < 0 || nx >= mapWidth) continue
                        val nidx = ny * mapWidth + nx
                        if (!dilated[nidx] || visited[nidx]) continue
                        visited[nidx] = true
                        queue.add(Pair(ny, nx))
                    }
                }
                components.add(comp)
            }
        }

        components.sortByDescending { it.size }
        val capped = components.take(MAX_CANDIDATES)

        val boxes = mutableListOf<BoundingBox>()
        for (comp in capped) {
            val ys = comp.map { it.first }
            val xs = comp.map { it.second }
            val minX = xs.minOrNull() ?: continue
            val maxX = xs.maxOrNull() ?: continue
            val minY = ys.minOrNull() ?: continue
            val maxY = ys.maxOrNull() ?: continue
            val width = maxX - minX + 1
            val height = maxY - minY + 1

            var sum = 0.0
            for ((y, x) in comp) sum += probMap[y * mapWidth + x]
            val mean = sum / comp.size
            if (mean < BOX_THRESH) continue

            val distance = UNCLIP * (width * height).toDouble() / (2.0 * (width + height))
            val leftD = minX - distance
            val topD = minY - distance
            val rightD = maxX + distance
            val bottomD = maxY + distance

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