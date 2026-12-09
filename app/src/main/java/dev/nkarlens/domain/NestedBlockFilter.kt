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
    private const val MIN_TOLERANCE_PX = 8
    private const val CONTAINED_AREA_RATIO = 0.9

    fun filter(blocks: List<OcrBlock>): List<OcrBlock> {
        var current = blocks.toList()
        while (true) {
            val merged = mergeOneStep(current) ?: return current
            current = merged
        }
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
                val bInA = contains(a.bbox, b.bbox) || nearContains(a.bbox, b.bbox)
                val aInB = contains(b.bbox, a.bbox) || nearContains(b.bbox, a.bbox)
                if (bInA && !aInB) return mergeInto(blocks, containedIndex = j, containerIndex = i)
                if (aInB && !bInA) return mergeInto(blocks, containedIndex = i, containerIndex = j)
                if (bInA && aInB) {
                    // Равные прямоугольники: поздний в ранний.
                    return mergeInto(blocks, maxOf(i, j), minOf(i, j))
                }
            }
        }
        return null
    }

    private fun mergeInto(
        blocks: List<OcrBlock>,
        containedIndex: Int,
        containerIndex: Int
    ): List<OcrBlock> {
        val container = blocks[containerIndex]
        val contained = blocks[containedIndex]
        val lines = (container.lines + contained.lines).sortedWith(
            compareBy({ band(it) }, { it.bbox.left })
        )
        val merged = OcrBlock.fromLines(lines, container.type)
        return blocks.filterIndexed { index, _ ->
            index != containedIndex && index != containerIndex
        }.toMutableList().apply { add(minOf(containedIndex, containerIndex), merged) }
    }

    /** Полоса чтения детектора: round(centerY / 40) = (centerY + 20) / 40. */
    private fun band(line: OcrLine): Int = (line.bbox.centerY + 20) / 40

    /** Вложенность с включёнными границами. */
    private fun contains(outer: BoundingBox, inner: BoundingBox): Boolean =
        outer.left <= inner.left && inner.right <= outer.right &&
            outer.top <= inner.top && inner.bottom <= outer.bottom

    /**
     * Почти-вложенность: меньший блок может выступать за контейнер на
     * [tolerancePx]. Только для заметно меньшего блока, чтобы не склеить
     * соседние колонки сопоставимого размера.
     */
    private fun nearContains(outer: BoundingBox, inner: BoundingBox): Boolean {
        if (area(inner) * 100L > area(outer) * (CONTAINED_AREA_RATIO * 100).toLong()) return false
        val tolerance = tolerancePx(outer)
        return inner.left >= outer.left - tolerance &&
            inner.right <= outer.right + tolerance &&
            inner.top >= outer.top - tolerance &&
            inner.bottom <= outer.bottom + tolerance
    }

    private fun tolerancePx(outer: BoundingBox): Int =
        maxOf(MIN_TOLERANCE_PX, (TOLERANCE_RATIO * minOf(outer.width, outer.height)).toInt())

    private fun area(box: BoundingBox): Long = box.width.toLong() * box.height.toLong()
}
