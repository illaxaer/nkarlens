package dev.nkarlens.ocr.paddle

import dev.nkarlens.ocr.BoundingBox
import dev.nkarlens.ocr.DetectedLayout
import dev.nkarlens.ocr.TextComponent
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

object DetPostprocess {

    const val THRESHOLD = 0.3f
    const val BOX_THRESH = 0.6f
    const val UNCLIP = 1.5f
    const val MAX_CANDIDATES = 1000
    private const val MAX_POINTS_PER_COMPONENT = 4000

    // Per-component statistics accumulated during BFS instead of materialized
    // pixel lists: a dense 2000x1152 page used to box tens of MB of Pair
    // coordinates per frame into ArrayDeque + MutableList. When component
    // geometry is requested for perspective detection, pixels are collected
    // into one reusable primitive array per component and subsampled.
    private class Component(
        val size: Int,
        val minX: Int,
        val maxX: Int,
        val minY: Int,
        val maxY: Int,
        val sum: Double,
        val pixels: IntArray?,
    )

    fun process(probMap: FloatArray, mapWidth: Int, mapHeight: Int, imageWidth: Int, imageHeight: Int): List<BoundingBox> =
        processInternal(probMap, mapWidth, mapHeight, imageWidth, imageHeight, collectComponents = false).boxes

    /** Same det pass as [process], additionally exposing component point clouds. */
    fun processLayout(
        probMap: FloatArray,
        mapWidth: Int,
        mapHeight: Int,
        imageWidth: Int,
        imageHeight: Int,
    ): DetectedLayout =
        processInternal(probMap, mapWidth, mapHeight, imageWidth, imageHeight, collectComponents = true)

    private fun processInternal(
        probMap: FloatArray,
        mapWidth: Int,
        mapHeight: Int,
        imageWidth: Int,
        imageHeight: Int,
        collectComponents: Boolean,
    ): DetectedLayout {
        if (mapWidth <= 0 || mapHeight <= 0) return DetectedLayout()
        if (probMap.size < mapWidth * mapHeight) return DetectedLayout()

        val mask = BooleanArray(mapWidth * mapHeight) { probMap[it] > THRESHOLD }
        if (!mask.any()) return DetectedLayout()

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
        var pixelBuf = IntArray(256)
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
                var pixelCount = 0
                while (count > 0) {
                    val idx = queue[head]
                    head = (head + 1) % queue.size
                    count--
                    val y = idx / mapWidth
                    val x = idx - y * mapWidth
                    size++
                    if (collectComponents) {
                        if (pixelCount == pixelBuf.size) {
                            pixelBuf = pixelBuf.copyOf(pixelBuf.size * 2)
                        }
                        pixelBuf[pixelCount++] = idx
                    }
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
                components.add(
                    Component(
                        size = size,
                        minX = minX,
                        maxX = maxX,
                        minY = minY,
                        maxY = maxY,
                        sum = sum,
                        pixels = if (collectComponents) pixelBuf.copyOf(pixelCount) else null,
                    ),
                )
            }
        }

        components.sortByDescending { it.size }
        val capped = components.take(MAX_CANDIDATES)

        val boxes = mutableListOf<BoundingBox>()
        val textComponents = mutableListOf<TextComponent>()
        val sx = imageWidth.toDouble() / mapWidth
        val sy = imageHeight.toDouble() / mapHeight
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
            if (collectComponents) {
                val rawBox = BoundingBox(
                    iround(comp.minX * sx),
                    iround(comp.minY * sy),
                    iround((comp.maxX + 1) * sx),
                    iround((comp.maxY + 1) * sy),
                )
                val pixels = comp.pixels ?: IntArray(0)
                val step = if (pixels.size > MAX_POINTS_PER_COMPONENT) {
                    (pixels.size + MAX_POINTS_PER_COMPONENT - 1) / MAX_POINTS_PER_COMPONENT
                } else {
                    1
                }
                val sampled = if (step == 1) pixels.size else (pixels.size + step - 1) / step
                val points = FloatArray(sampled * 2)
                var k = 0
                var p = 0
                while (p < pixels.size && k < sampled) {
                    val idx = pixels[p]
                    val y = idx / mapWidth
                    val x = idx - y * mapWidth
                    points[k * 2] = (x * sx).toFloat()
                    points[k * 2 + 1] = (y * sy).toFloat()
                    k++
                    p += step
                }
                textComponents.add(
                    TextComponent(
                        bbox = rawBox,
                        points = if (k == sampled) points else points.copyOf(k * 2),
                        area = comp.size,
                        meanProb = mean.toFloat(),
                    ),
                )
            }
        }
        return DetectedLayout(boxes = boxes, components = textComponents)
    }

    private fun iround(value: Double): Int =
        if (value >= 0) floor(value + 0.5).toInt() else -floor(-value + 0.5).toInt()
}
