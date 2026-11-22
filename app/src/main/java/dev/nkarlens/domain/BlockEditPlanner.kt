package dev.nkarlens.domain

import dev.nkarlens.ocr.BoundingBox
import dev.nkarlens.ocr.OcrLine

/**
 * Рамка ручной правки: селекторный прямоугольник в координатах битмапа.
 * [forcedLines] != null → членство рамки задано вручную («распознать заново»)
 * и выигрывает у геометрии; сами строки исключаются из общего пула.
 */
data class EditFrame(
    val id: Int,
    val rect: BoundingBox,
    val forcedLines: List<OcrLine>? = null,
)

/** Что произошло с блоком при применении правки. */
enum class BlockChange { UNCHANGED, CHANGED, NEW }

/** Блок, вышедший из «Готово»: строки уже отсортированы (top,left). */
data class PlannedBlock(
    val id: Int,
    val lines: List<OcrLine>,
    val bbox: BoundingBox,
    val change: BlockChange,
)

/**
 * Итог «Готово»: [blocks] отсортированы (top,left), у нетронутых блоков
 * сохранён прежний id и экземпляр перевода не меняется (Task 6),
 * [removedIds] — прежние блоки, не попавшие в вывод.
 */
data class EditPlan(
    val blocks: List<PlannedBlock>,
    val removedIds: List<Int>,
)

/**
 * Чистая пересборка состава блоков по рамкам (v1.4, дизайн §Механика состава).
 *
 * Правила:
 * - строка принадлежит рамке ⟺ центр её бокса внутри rect (полуоткрыто:
 *   left ≤ cx < right, top ≤ cy < bottom);
 * - коллизия: меньшая площадь рамки, при равной — ближе центр рамки к
 *   центру строки; далее — первая по списку;
 * - forcedLines: членство рамки = ровно forced, строки форса исключены
 *   из пула (форс выигрывает у геометрии);
 * - строка вне рамок → отдельный блок-NEW из одной строки;
 * - пустая рамка и блок без букв (BlockTextFilter.hasLetters) выбрасываются;
 * - строки блока сортируются (top,left);
 * - диф: id в existing и строки упорядоченно равны → UNCHANGED;
 *   id в existing, строки другие → CHANGED; иначе NEW с постоянным id
 *   max(existing)+1… по порядку вывода;
 * - вывод отсортирован (top,left); removedIds = ключи existing вне вывода.
 */
object BlockEditPlanner {

    private val lineOrder = compareBy<OcrLine>({ it.bbox.top }, { it.bbox.left })

    fun plan(
        frames: List<EditFrame>,
        allLines: List<OcrLine>,
        existing: Map<Int, List<OcrLine>>,
    ): EditPlan {
        val forced = frames.mapNotNull { it.forcedLines }.flatten().toSet()
        val pool = allLines.filter { it !in forced }

        // Члены по форсу — сразу; геометрия в форс-рамки не пишет.
        val members = LinkedHashMap<Int, MutableList<OcrLine>>()
        frames.forEach { f ->
            members[f.id] = (f.forcedLines?.toMutableList() ?: mutableListOf())
        }

        val assigned = HashSet<OcrLine>()
        for (l in pool) {
            val winner = frames
                .filter { it.forcedLines == null && containsCenter(it.rect, l.bbox) }
                .minWithOrNull(
                    compareBy({ it.rect.width * it.rect.height }, { it.rect.centerDistance(l.bbox) })
                )
            if (winner != null) {
                members.getValue(winner.id).add(l)
                assigned.add(l)
            }
        }

        data class Draft(val id: Int, val lines: List<OcrLine>, val bbox: BoundingBox)

        // пустая рамка выбрасывается до union (у неё нет bbox)
        val frameDrafts = frames.mapNotNull { f ->
            val lines = members.getValue(f.id).sortedWith(lineOrder)
            if (lines.isEmpty()) null else Draft(f.id, lines, unionOf(lines))
        }
        val orphanDrafts = pool.filter { it !in assigned }.map { l ->
            Draft(Int.MIN_VALUE, listOf(l), l.bbox) // id-заглушка сироты: никогда не в existing
        }
        val drafts = frameDrafts + orphanDrafts

        // пустые и безбуквенные выбрасываются (зеркалит DF4)
        val kept = drafts.filter { d ->
            d.lines.isNotEmpty() && BlockTextFilter.hasLetters(d.lines.joinToString("\n") { it.text })
        }.sortedWith(compareBy({ it.bbox.top }, { it.bbox.left }))

        var nextId = (existing.keys.maxOrNull() ?: -1) + 1
        val blocks = kept.map { d ->
            if (d.id in existing) PlannedBlock(d.id, d.lines, d.bbox, changeOf(d.id, d.lines, existing))
            else PlannedBlock(nextId++, d.lines, d.bbox, BlockChange.NEW)
        }

        val present = blocks.map { it.id }.toSet()
        val removedIds = existing.keys.filter { it !in present }.sorted()
        return EditPlan(blocks, removedIds)
    }

    /** Полуоткрытая проверка: центр строки внутри rect. */
    private fun containsCenter(rect: BoundingBox, box: BoundingBox): Boolean =
        rect.left <= box.centerX && box.centerX < rect.right &&
            rect.top <= box.centerY && box.centerY < rect.bottom

    private fun changeOf(id: Int, lines: List<OcrLine>, existing: Map<Int, List<OcrLine>>): BlockChange {
        val old = existing.getValue(id).sortedWith(lineOrder)
        return if (old == lines) BlockChange.UNCHANGED else BlockChange.CHANGED
    }

    private fun unionOf(lines: List<OcrLine>): BoundingBox =
        lines.drop(1).fold(lines.first().bbox) { acc, l -> acc.union(l.bbox) }
}
