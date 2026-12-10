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
        return null
    }

    private fun mergeInto(
        blocks: List<OcrBlock>,
        containedIndex: Int,
        containerIndex: Int
    ): List<OcrBlock> {
        val container = blocks[containerIndex]
        val contained = blocks[containedIndex]
        val lines = dedupeLines(container.lines + contained.lines).sortedWith(
            compareBy({ band(it) }, { it.bbox.left })
        )
        val merged = OcrBlock.fromLines(lines, container.type)
        return blocks.filterIndexed { index, _ ->
            index != containedIndex && index != containerIndex
        }.toMutableList().apply { add(minOf(containedIndex, containerIndex), merged) }
    }

    /** Полоса чтения детектора: round(centerY / 40) = (centerY + 20) / 40. */
    private fun band(line: OcrLine): Int = (line.bbox.centerY + 20) / 40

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
