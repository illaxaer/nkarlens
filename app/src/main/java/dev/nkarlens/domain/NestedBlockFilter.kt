package dev.nkarlens.domain

import dev.nkarlens.ocr.OcrBlock

/**
 * Решение 2026-11-25 (device round 3): детекция иногда порождает
 * 1-символьные блоки-обрывки, целиком лежащие внутри настоящего
 * текстового блока. До правки рамок такие блоки становятся вложенными
 * рамками сеанса и мелкими карточками в списке.
 *
 * Правило зеркалит планер (BlockEditPlanner, 1-символьное правило):
 * блок с текстом ≤1 символа, чей bbox полностью внутри bbox другого
 * блока с текстом >1 символа, выбрасывается. Многосимвольные вложенные
 * блоки НЕ трогаем (могут быть законными колонками/заголовками).
 * Одиночная буква вне чужих блоков остаётся.
 */
object NestedBlockFilter {
    fun filter(blocks: List<OcrBlock>): List<OcrBlock> =
        blocks.filterNot { block ->
            val text = block.text.trim()
            text.length <= 1 && blocks.any { other ->
                other !== block &&
                    other.text.trim().length > 1 &&
                    other.bbox.left <= block.bbox.left &&
                    block.bbox.right <= other.bbox.right &&
                    other.bbox.top <= block.bbox.top &&
                    block.bbox.bottom <= other.bbox.bottom
            }
        }
}
