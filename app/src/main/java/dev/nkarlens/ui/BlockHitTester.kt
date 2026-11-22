package dev.nkarlens.ui

import dev.nkarlens.ocr.BoundingBox

/**
 * Хит-тест тапа по блокам в системе координат изображения: наименьшая по
 * площади рамка, содержащая точку (границы включительно); при равной
 * площади — первая по списку.
 *
 * Чистая логика без Android — покрыта [BlockHitTesterTest].
 */
object BlockHitTester {

    fun blockAt(boxes: List<Pair<Int, BoundingBox>>, x: Float, y: Float): Int? =
        boxes.asSequence()
            .filter { (_, box) ->
                x >= box.left && x <= box.right && y >= box.top && y <= box.bottom
            }
            .minByOrNull { (_, box) -> box.width * box.height }
            ?.first
}
