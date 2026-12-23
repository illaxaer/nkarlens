package dev.nkarlens.domain

import dev.nkarlens.ocr.BoundingBox
import dev.nkarlens.ocr.OcrBlock
import dev.nkarlens.ocr.OcrLine

/**
 * Решение 2026-11-25 (device round 4): блок, целиком вложенный в другой,
 * сливается с ним, а не выбрасывается. Десктоп-доказательство
 * (IMG20261121123813): обрезки «ու»/«և»/«Բրեյնոգրաֆ» — дополнительные
 * слова реальных строк, выбрасывание теряло текст.
 *
 * Порядок строк после слияния — полоса чтения детектора: ключ
 * ((centerY + 20) / 40), затем left — зеркалит сортировку det-постпроцесса
 * round(y_center / 40). Строки контейнера уже идут полосами, полная
 * пересортировка для них ≈ no-op, обрезки встают на своё место в ряду.
 *
 * Замечание: для колоночных блоков (узкая полоса, много строк) tie-break
 * по left внутри полосы может перемешать порядок — на фото с обрезками
 * вложенности живут в параграфах, принято.
 *
 * Цепочки A⊂B⊂C сливаются в самый внешний. Равные прямоугольники —
 * детерминированно поздний в ранний. Частичное пересечение и одиночные
 * блоки не трогаются.
 *
 * Допуск 2026-12-09 (DSC_0036): колонка названий [157,763,645,1624] почти
 * целиком лежит в числовом блоке [177,729,1251,3382], но левый край на
 * 20 px левее — строгая вложенность не срабатывала, и названия дублировались.
 * Почти-вложенность считаем с допуском max(8 px, 2% меньшей стороны
 * контейнера), чтобы правило не зависело от масштаба фото (2000/960).
 * Допуск применяется только к заметно меньшему блоку (площадь < 90%
 * контейнера), иначе соседние колонки схожего размера могли бы слипнуться.
 */
object NestedBlockFilter {

    private const val TOLERANCE_RATIO = 0.02
    private const val NUMERIC_TOLERANCE_RATIO = 0.05
    private const val MIN_TOLERANCE_PX = 8
    private const val CONTAINED_AREA_RATIO = 0.9
    private const val FRAGMENT_AREA_RATIO = 0.95
    private const val FRAGMENT_HEIGHT_RATIO = 1.6f
    private const val FRAGMENT_OVERLAP_RATIO = 0.6f
    private const val FRAGMENT_GAP_FACTOR = 1.8f
    private const val ROW_CENTER_TOLERANCE_FACTOR = 0.28

    fun filter(blocks: List<OcrBlock>): List<OcrBlock> {
        var current = blocks.toList()
        while (true) {
            val merged = mergeOneStep(current) ?: return dedupeBlocks(current)
            current = merged
        }
    }

    /**
     * Дедуп нужен и без слияния: сегментатор может сразу положить
     * обрезок-дубль в тот же блок, что и полную строку (DSC_0036, «ձևով»).
     */
    private fun dedupeBlocks(blocks: List<OcrBlock>): List<OcrBlock> =
        blocks.map { block ->
            val lines = dedupeLines(block.lines)
            if (lines.size == block.lines.size) block else OcrBlock.fromLines(lines, block.type)
        }

    /**
     * Сливает одну пару «вложенный → контейнер»; null, когда пар больше нет.
     * Каждое слияние уменьшает список на единицу — цикл завершается.
     */
    private fun mergeOneStep(blocks: List<OcrBlock>): List<OcrBlock>? {
        for (i in blocks.indices) {
            for (j in blocks.indices) {
                if (i == j) continue
                val a = blocks[i]
                val b = blocks[j]
                val bInA = contains(a.bbox, b.bbox) || nearContains(a, b)
                val aInB = contains(b.bbox, a.bbox) || nearContains(b, a)
                if (bInA && !aInB) return mergeInto(blocks, containedIndex = j, containerIndex = i)
                if (aInB && !bInA) return mergeInto(blocks, containedIndex = i, containerIndex = j)
                if (bInA && aInB) {
                    // Равные прямоугольники: поздний в ранний.
                    return mergeInto(blocks, maxOf(i, j), minOf(i, j))
                }
            }
        }
        // Same-row fragments of a justified line can fall just outside the
        // paragraph's union bbox (e.g. the first word of an aligned poster
        // starts higher/wider than the rest of the paragraph). Absorb only
        // single-line fragments into multi-line blocks so two table columns
        // are not glued together by this fallback.
        for (i in blocks.indices) {
            for (j in blocks.indices) {
                if (i == j) continue
                val targets = sameRowMergeTargets(blocks, containerIndex = i, fragmentIndex = j)
                if (targets != null) {
                    return mergeInto(blocks, containedIndices = targets, containerIndex = i)
                }
            }
        }
        return null
    }

    private fun mergeInto(
        blocks: List<OcrBlock>,
        containedIndex: Int,
        containerIndex: Int
    ): List<OcrBlock> = mergeInto(blocks, containedIndices = listOf(containedIndex), containerIndex = containerIndex)

    private fun mergeInto(
        blocks: List<OcrBlock>,
        containedIndices: List<Int>,
        containerIndex: Int,
    ): List<OcrBlock> {
        val container = blocks[containerIndex]
        val lines = ArrayList<OcrLine>(container.lines)
        for (index in containedIndices) lines += blocks[index].lines
        val merged = OcrBlock.fromLines(readingOrder(dedupeLines(lines)), container.type)
        val removed = containedIndices.toSet() + containerIndex
        val insertAt = minOf(containerIndex, containedIndices.min())
        return blocks.filterIndexed { index, _ ->
            index !in removed
        }.toMutableList().apply { add(insertAt, merged) }
    }

    /**
     * Reading order inside a merged block must follow visual rows, not a fixed
     * 40 px detector band: on a rectified A4 photo the line pitch is ~32 px, so
     * two adjacent rows fall into the same band and left-sorting interleaves
     * fragments from the next row. Fragments of the same row differ in box
     * height (skew), but their vertical centers stay within [ROW_CENTER_TOLERANCE_FACTOR]
     * of the median height, so the row center is width-weighted like in
     * BlockSegmenter.
     */
    private fun readingOrder(lines: List<OcrLine>): List<OcrLine> {
        if (lines.size < 2) return lines
        val heights = lines.map { it.bbox.height.toDouble() }.sorted()
        val tolerance = maxOf(1.0, heights[heights.size / 2] * ROW_CENTER_TOLERANCE_FACTOR)
        val ordered = lines.sortedWith(
            compareBy({ (it.bbox.top + it.bbox.bottom) / 2.0 }, { it.bbox.left }, { it.bbox.top }),
        )
        val rows = ArrayList<MutableList<OcrLine>>()
        val rowCenters = ArrayList<Double>()
        for (line in ordered) {
            val center = (line.bbox.top + line.bbox.bottom) / 2.0
            val currentRow = rows.size - 1
            if (currentRow < 0 || center - rowCenters[currentRow] > tolerance) {
                rows += mutableListOf(line)
                rowCenters += center
            } else {
                val row = rows[currentRow]
                var weightSum = 0.0
                var centerSum = 0.0
                for (member in row) {
                    val weight = maxOf(1, member.bbox.width).toDouble()
                    weightSum += weight
                    centerSum += ((member.bbox.top + member.bbox.bottom) / 2.0) * weight
                }
                val weight = maxOf(1, line.bbox.width).toDouble()
                weightSum += weight
                centerSum += center * weight
                row += line
                rowCenters[currentRow] = centerSum / weightSum
            }
        }
        val result = ArrayList<OcrLine>(lines.size)
        for (row in rows) {
            result += linesInRow(row)
        }
        return result
    }

    private fun linesInRow(row: List<OcrLine>): List<OcrLine> =
        row.sortedWith(compareBy({ it.bbox.left }, { it.bbox.top }))

    /**
     * Single-line fragment that shares a row with one of the lines of a
     * multi-line block: the same detector condition as BoxMerger, but allowing
     * a wider horizontal gap (justified text leaves large spaces) and merging
     * the block instead of discarding/re-recognizing the fragment.
     */
    private fun sameRowMergeTargets(
        blocks: List<OcrBlock>,
        containerIndex: Int,
        fragmentIndex: Int,
    ): List<Int>? {
        val container = blocks[containerIndex]
        val fragment = blocks[fragmentIndex]
        if (fragment.lines.size != 1 || container.lines.size < 2) return null
        val outerArea = area(container.bbox)
        if (outerArea <= 0L || area(fragment.bbox) * 100L > outerArea * (FRAGMENT_AREA_RATIO * 100).toLong()) {
            return null
        }
        val line = fragment.lines[0]
        val lineHeight = line.bbox.height.toFloat()
        if (lineHeight <= 0f) return null
        var sameRow = false
        for (candidate in container.lines) {
            if (!sameRowWithinGap(line.bbox, candidate.bbox)) continue
            sameRow = true
            break
        }
        if (!sameRow) return null
        val overlapsContainer = minOf(line.bbox.right, container.bbox.right) >
            maxOf(line.bbox.left, container.bbox.left)
        if (overlapsContainer) return listOf(fragmentIndex)
        // A lone block to the right/left of a multi-line paragraph is usually a
        // table cell or a caption column. Allow it only when it continues a
        // justified row with another single-line fragment on the same side
        // (e.g. «Բրեյնոգրաֆ» + «հայկական»): the row is fragmented into words.
        val witness = sameRowChainWitnessIndex(blocks, container, fragmentIndex, line.bbox)
        if (witness < 0) return null
        return listOf(fragmentIndex, witness)
    }

    private fun sameRowWithinGap(a: BoundingBox, b: BoundingBox): Boolean {
        val aHeight = a.height.toFloat()
        val bHeight = b.height.toFloat()
        if (aHeight <= 0f || bHeight <= 0f) return false
        val minHeight = minOf(aHeight, bHeight)
        val maxHeight = maxOf(aHeight, bHeight)
        if (maxHeight > minHeight * FRAGMENT_HEIGHT_RATIO) return false
        val verticalOverlap = minOf(a.bottom, b.bottom) - maxOf(a.top, b.top)
        if (verticalOverlap < minHeight * FRAGMENT_OVERLAP_RATIO) return false
        val horizontalGap = maxOf(0, maxOf(a.left, b.left) - minOf(a.right, b.right))
        return horizontalGap <= minHeight * FRAGMENT_GAP_FACTOR
    }

    private fun sameRowChainWitnessIndex(
        blocks: List<OcrBlock>,
        container: OcrBlock,
        fragmentIndex: Int,
        lineBox: BoundingBox,
    ): Int {
        val toRight = lineBox.left >= container.bbox.right
        val toLeft = lineBox.right <= container.bbox.left
        if (!toRight && !toLeft) return -1
        for (k in blocks.indices) {
            if (k == fragmentIndex) continue
            val other = blocks[k]
            if (other === container) continue
            if (other.lines.size != 1) continue
            val otherBox = other.lines[0].bbox
            val onSameSide = if (toRight) {
                otherBox.left >= lineBox.right
            } else {
                otherBox.right <= lineBox.left
            }
            if (!onSameSide) continue
            if (sameRowWithinGap(lineBox, otherBox)) return k
        }
        return -1
    }

    /**
     * Убирает строки, которые детектор выдал дважды: точный дубль или
     * обрезок-слово внутри уже существующей строки (DSC_0036: «ձևով»
     * отдельным блоком внутри «Տավարի միս թայերեն ձևով» давал лишнюю
     * ячейку «Формально»/«In a way»). Дополнительные слова реальных строк
     * («ու», «և») не являются подстроками и сохраняются.
     */
    private fun dedupeLines(lines: List<OcrLine>): List<OcrLine> {
        val kept = mutableListOf<OcrLine>()
        for (line in lines) {
            val duplicateIndex = kept.indexOfFirst { isDuplicate(line, it) }
            if (duplicateIndex < 0) {
                kept += line
            } else if (line.text.trim().length > kept[duplicateIndex].text.trim().length) {
                kept[duplicateIndex] = line
            }
        }
        return kept
    }

    private fun isDuplicate(a: OcrLine, b: OcrLine): Boolean {
        val first = normalizeLineText(a.text)
        val second = normalizeLineText(b.text)
        if (first.isEmpty() || second.isEmpty()) return false
        if (!overlaps(a.bbox, b.bbox)) return false
        if (first == second) return true
        val (shorter, longer) =
            if (first.length <= second.length) first to second else second to first
        if (shorter.length < 2) return false
        return Regex(
            "(?<![\\p{L}\\p{N}])${Regex.escape(shorter)}(?![\\p{L}\\p{N}])",
            RegexOption.IGNORE_CASE,
        ).containsMatchIn(longer)
    }

    private fun normalizeLineText(text: String): String =
        text.trim().replace(Regex("\\s+"), " ").lowercase()

    private fun overlaps(a: BoundingBox, b: BoundingBox): Boolean =
        minOf(a.bottom, b.bottom) > maxOf(a.top, b.top) &&
            minOf(a.right, b.right) > maxOf(a.left, b.left)

    /** Вложенность с включёнными границами. */
    private fun contains(outer: BoundingBox, inner: BoundingBox): Boolean =
        outer.left <= inner.left && inner.right <= outer.right &&
            outer.top <= inner.top && inner.bottom <= outer.bottom

    /**
     * Почти-вложенность: меньший блок может выступать за контейнер на
     * [tolerancePx]. Только для заметно меньшего блока, чтобы не склеить
     * соседние колонки сопоставимого размера. Числовые/латинские обрезки
     * (без армянских букв) — ячейки таблицы, им разрешён более широкий
     * допуск: на DSC_0036 нижние ценовые ряды выходят за край таблицы
     * на 23–45 px при масштабе 2000.
     */
    private fun nearContains(outer: OcrBlock, inner: OcrBlock): Boolean {
        val outerBox = outer.bbox
        val innerBox = inner.bbox
        if (area(innerBox) * 100L > area(outerBox) * (CONTAINED_AREA_RATIO * 100).toLong()) return false
        val tolerance = tolerancePx(outerBox, inner)
        return innerBox.left >= outerBox.left - tolerance &&
            innerBox.right <= outerBox.right + tolerance &&
            innerBox.top >= outerBox.top - tolerance &&
            innerBox.bottom <= outerBox.bottom + tolerance
    }

    private fun tolerancePx(outer: BoundingBox, inner: OcrBlock): Int {
        val ratio = if (ArmenianTextFilter.hasArmenian(inner.text)) {
            TOLERANCE_RATIO
        } else {
            NUMERIC_TOLERANCE_RATIO
        }
        return maxOf(MIN_TOLERANCE_PX, (ratio * minOf(outer.width, outer.height)).toInt())
    }

    private fun area(box: BoundingBox): Long = box.width.toLong() * box.height.toLong()
}
