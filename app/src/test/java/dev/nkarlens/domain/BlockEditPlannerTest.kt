package dev.nkarlens.domain

import dev.nkarlens.ocr.BoundingBox
import dev.nkarlens.ocr.OcrLine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Правила BlockEditPlanner: членство по центрам (полуоткрыто),
 * коллизии (меньшая площадь → ближе центр), форс, сироты,
 * пустые/безбуквенные выбрасываются, диф по строкам, id, порядок.
 */
class BlockEditPlannerTest {

    private fun line(text: String, l: Int, t: Int, r: Int, b: Int) =
        OcrLine(text = text, confidence = 90, bbox = BoundingBox(l, t, r, b))

    private fun frame(id: Int, l: Int, t: Int, r: Int, b: Int, forced: List<OcrLine>? = null) =
        EditFrame(id, BoundingBox(l, t, r, b), forced)

    @Test
    fun `center membership`() {
        val a = line("ա", 50, 40, 150, 60)    // центр (100,50) внутри рамки
        val b = line("բ", 300, 40, 400, 60)   // центр (350,50) вне рамки
        val plan = BlockEditPlanner.plan(
            listOf(frame(1, 0, 0, 200, 100)),
            listOf(a, b),
            emptyMap(),
        )
        assertEquals(1, plan.blocks.size)
        assertEquals(listOf(a), plan.blocks.single().lines)
        // b вне рамок выбрасывается: рамки = белый список (решение 2026-11-25)
    }

    @Test
    fun `half-open edge`() {
        // центр ровно на общей границе x=200 → правая рамка (cx<200 мимо левой)
        val a = line("ա", 150, 40, 250, 60)
        val z = line("զ", 0, 900, 100, 920) // в existing, вне пула: даёт обеим рамкам стабильные id
        val planX = BlockEditPlanner.plan(
            listOf(frame(1, 0, 0, 200, 100), frame(2, 200, 0, 400, 100)),
            listOf(a),
            mapOf(1 to listOf(z), 2 to listOf(z)),
        )
        assertEquals(1, planX.blocks.size)
        assertEquals(2, planX.blocks.single().id)
        assertEquals(listOf(1), planX.removedIds) // пустая левая рамка выброшена

        // центр ровно на границе y=200 → нижняя рамка
        val v = line("գ", 40, 150, 60, 250)
        val planY = BlockEditPlanner.plan(
            listOf(frame(3, 0, 0, 100, 200), frame(4, 0, 200, 100, 400)),
            listOf(v),
            mapOf(3 to listOf(z), 4 to listOf(z)),
        )
        assertEquals(1, planY.blocks.size)
        assertEquals(4, planY.blocks.single().id)
        assertEquals(listOf(3), planY.removedIds)
    }

    @Test
    fun `collision smaller area wins`() {
        val a = line("ա", 120, 80, 200, 120)  // центр (160,100) в обеих рамках
        val z = line("զ", 0, 900, 100, 920)
        val plan = BlockEditPlanner.plan(
            listOf(frame(10, 0, 0, 400, 200), frame(11, 80, 60, 240, 140)),
            listOf(a),
            mapOf(10 to listOf(z), 11 to listOf(z)),
        )
        assertEquals(1, plan.blocks.size)
        assertEquals(11, plan.blocks.single().id)
        assertEquals(listOf(10), plan.removedIds) // большая рамка пуста → выброшена
    }

    @Test
    fun `collision tie nearer center`() {
        // равные площади (200×100), центр строки (170,50):
        // центр рамки 2 (200,50) ближе, чем центр рамки 1 (100,50)
        val a = line("ա", 120, 40, 220, 60)
        val z = line("զ", 0, 900, 100, 920)
        val plan = BlockEditPlanner.plan(
            listOf(frame(1, 0, 0, 200, 100), frame(2, 100, 0, 300, 100)),
            listOf(a),
            mapOf(1 to listOf(z), 2 to listOf(z)),
        )
        assertEquals(1, plan.blocks.size)
        assertEquals(2, plan.blocks.single().id)
        assertEquals(listOf(1), plan.removedIds)
    }

    @Test
    fun `forced lines replace and win`() {
        val x = line("ժ", 500, 40, 600, 60)   // центр вне рамки 1, внутри рамки 2
        val y = line("լ", 50, 40, 150, 60)   // геометрически внутри рамки 1
        val plan = BlockEditPlanner.plan(
            listOf(frame(1, 0, 0, 200, 100, forced = listOf(x)), frame(2, 400, 0, 700, 100)),
            listOf(x, y),
            emptyMap(),
        )
        assertEquals(listOf(x), plan.blocks.first { it.lines == listOf(x) }.lines)
        assertTrue("рамка 2 не получает x: он форс рамки 1", plan.blocks.none { it.id == 2 })
        // форс-рамка не получает геометрических членов: y не зачислен и,
        // как непокрытый форсом, выбрасывается (белый список, 2026-11-25)
        assertTrue(plan.blocks.none { it.lines == listOf(y) })
    }

    @Test
    fun `unclaimed line is dropped`() {
        val a = line("ա", 900, 900, 990, 990)  // мимо всех рамок
        val plan = BlockEditPlanner.plan(emptyList(), listOf(a), emptyMap())
        // рамки = белый список: непокрытая строка выбрасывается, а не
        // становится своим блоком (решение пользователя 2026-11-25)
        assertTrue(plan.blocks.isEmpty())
        assertTrue(plan.removedIds.isEmpty())
    }

    @Test
    fun `single-char block inside other text block is dropped`() {
        // 1-символьный блок целиком внутри другого текстового блока — мусор OCR
        // (решение пользователя 2026-11-25); коллизия отдаёт его в собственную
        // крошечную рамку, но на выходе он выбрасывается
        val big = line("տեքստ", 100, 100, 400, 140)
        val tiny = line("ր", 200, 110, 210, 130)
        val plan = BlockEditPlanner.plan(
            listOf(frame(1, 50, 50, 450, 200), frame(2, 195, 105, 215, 135)),
            listOf(big, tiny),
            emptyMap(),
        )
        assertEquals(1, plan.blocks.size)
        assertEquals(listOf(big), plan.blocks.single().lines)
    }

    @Test
    fun `standalone single-char block is kept`() {
        // одиночная буква вне чужих рамок — легитимное слово (напр. «և»)
        val solo = line("և", 700, 700, 710, 720)
        val plan = BlockEditPlanner.plan(
            listOf(frame(1, 650, 650, 750, 750)),
            listOf(solo),
            emptyMap(),
        )
        assertEquals(1, plan.blocks.size)
        assertEquals(listOf(solo), plan.blocks.single().lines)
    }

    @Test
    fun `empty frame dropped`() {
        val plan = BlockEditPlanner.plan(
            listOf(frame(9, 0, 0, 50, 50)),
            emptyList(),
            emptyMap(),
        )
        assertTrue(plan.blocks.isEmpty())
        assertTrue(plan.removedIds.isEmpty())
    }

    @Test
    fun `letter-less block dropped`() {
        val a = line("300.00", 50, 40, 150, 60)
        val plan = BlockEditPlanner.plan(
            listOf(frame(1, 0, 0, 200, 100)),
            listOf(a),
            emptyMap(),
        )
        assertTrue(plan.blocks.isEmpty())
    }

    @Test
    fun `unchanged keeps id`() {
        val a = line("ա", 50, 40, 150, 60)
        val plan = BlockEditPlanner.plan(
            listOf(frame(5, 0, 0, 200, 100)),
            listOf(a),
            mapOf(5 to listOf(a)),
        )
        assertEquals(1, plan.blocks.size)
        assertEquals(5, plan.blocks.single().id)
        assertEquals(BlockChange.UNCHANGED, plan.blocks.single().change)
        assertEquals(listOf(a), plan.blocks.single().lines)
    }

    @Test
    fun `changed keeps id new lines`() {
        val a = line("ա", 50, 40, 150, 60)
        val b = line("բ", 50, 70, 150, 90)
        val plan = BlockEditPlanner.plan(
            listOf(frame(5, 0, 0, 200, 100)),
            listOf(a, b),
            mapOf(5 to listOf(a)),
        )
        assertEquals(1, plan.blocks.size)
        assertEquals(5, plan.blocks.single().id)
        assertEquals(BlockChange.CHANGED, plan.blocks.single().change)
        assertEquals(listOf(a, b), plan.blocks.single().lines) // сортировка (top,left)
    }

    @Test
    fun `new ids sequential`() {
        val x = line("դ", 500, 500, 600, 520)
        val a = line("ա", 100, 0, 200, 20)     // top 0
        val b = line("բ", 100, 100, 200, 120)  // top 100
        val plan = BlockEditPlanner.plan(
            listOf(
                frame(7, 450, 450, 650, 570),
                frame(-1, 50, 0, 250, 50),      // покрывает a
                frame(-2, 50, 100, 250, 150),   // покрывает b
            ),
            listOf(x, a, b),
            mapOf(7 to listOf(x)),
        )
        assertEquals(3, plan.blocks.size)
        // порядок вывода (top,left): a, b, x-блок; новые id по порядку: 8, 9
        assertEquals(8, plan.blocks.first { it.lines == listOf(a) }.id)
        assertEquals(9, plan.blocks.first { it.lines == listOf(b) }.id)
        assertEquals(BlockChange.UNCHANGED, plan.blocks.first { it.id == 7 }.change)
    }

    @Test
    fun `output sorted by top left`() {
        val low = line("ա", 100, 100, 200, 120)   // top 100
        val high = line("բ", 100, 0, 200, 20)     // top 0
        val plan = BlockEditPlanner.plan(
            listOf(frame(1, 50, 100, 250, 150), frame(2, 50, 0, 250, 50)),
            listOf(low, high),
            emptyMap(),
        )
        assertEquals(listOf(high, low), plan.blocks.map { it.lines.single() })
    }

    @Test
    fun `removed ids reported`() {
        val a = line("ա", 50, 40, 150, 60)
        val plan = BlockEditPlanner.plan(
            listOf(frame(5, 0, 0, 200, 100)),
            listOf(a),
            mapOf(5 to listOf(a), 7 to listOf(line("գ", 500, 500, 600, 520))),
        )
        assertEquals(1, plan.blocks.size)
        assertEquals(listOf(7), plan.removedIds)
    }

    @Test
    fun `slogan three blocks merge into one`() {
        // жалоба пользователя: один текст → 3 блока; одна рамка собирает его обратно
        val l1 = line("ՀԱՄԵՑԵՔ", 100, 0, 300, 40)
        val l2 = line("ԼԱՆՉԻ", 100, 50, 300, 90)
        val l3 = line("ԳՈՐԾԻՆԵՐ", 100, 100, 300, 140)
        val plan = BlockEditPlanner.plan(
            listOf(frame(1, 0, 0, 500, 200)),
            listOf(l1, l2, l3),
            mapOf(1 to listOf(l1), 2 to listOf(l2), 3 to listOf(l3)),
        )
        assertEquals(1, plan.blocks.size)
        assertEquals(1, plan.blocks.single().id)
        assertEquals(BlockChange.CHANGED, plan.blocks.single().change)
        assertEquals(listOf(l1, l2, l3), plan.blocks.single().lines)
        assertEquals(listOf(2, 3), plan.removedIds)
    }
}

class BlockEditPlannerPersistenceTest {
    @Test
    fun `plan keeps frame rect and dirty flag`() {
        val a = OcrLine("alpha", 90, BoundingBox(40, 40, 60, 60))
        val frame = EditFrame(1, BoundingBox(10, 10, 90, 90), dirty = true)
        val plan = BlockEditPlanner.plan(
            frames = listOf(frame),
            allLines = listOf(a),
            existing = mapOf(1 to listOf(a)),
        )
        val block = plan.blocks.single()
        assertEquals(BoundingBox(10, 10, 90, 90), block.frameRect)
        assertTrue(block.dirty)
    }

    @Test
    fun `new forced frame on empty existing creates first block`() {
        val fresh = OcrLine("հայերեն", 90, BoundingBox(350, 350, 600, 380))
        val plan = BlockEditPlanner.plan(
            listOf(EditFrame(-1, BoundingBox(333, 333, 666, 666), forcedLines = listOf(fresh))),
            listOf(fresh),
            emptyMap(),
        )
        val block = plan.blocks.single()
        assertEquals(0, block.id)
        assertEquals(BlockChange.NEW, block.change)
        assertEquals(listOf(fresh), block.lines)
        assertTrue(plan.removedIds.isEmpty())
    }
}
