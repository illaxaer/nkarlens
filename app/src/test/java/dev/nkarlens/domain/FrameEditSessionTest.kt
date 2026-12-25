package dev.nkarlens.domain

import dev.nkarlens.ocr.BoundingBox
import dev.nkarlens.ocr.OcrLine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Сценарии жестов FrameEditSession: координаты событий — image-space,
 * изображение 1000x1000, handleRadiusPx = 30.
 */
class FrameEditSessionTest {

    private val w = 1000
    private val h = 1000
    private val handle = 30f

    private fun line(text: String, l: Int, t: Int, r: Int, b: Int) =
        OcrLine(text, 90, BoundingBox(l, t, r, b))

    private fun start(vararg membership: Pair<Int, List<OcrLine>>) =
        FrameEditSession.start(
            membership = membership.toMap(),
            lines = membership.flatMap { it.second },
            imageWidth = w, imageHeight = h, handleRadiusPx = handle,
        )

    private fun frame(state: FrameEditState, id: Int): EditFrame =
        state.frames.first { it.id == id }

    // 1
    @Test
    fun `start builds frames from membership`() {
        val l1 = line("alpha", 140, 140, 160, 160)
        val l2 = line("beta", 340, 140, 360, 160)
        val l3 = line("gamma", 340, 240, 360, 260)
        val state = start(1 to listOf(l1), 2 to listOf(l2, l3))

        assertTrue(state.active)
        assertNull(state.selectedFrameId)
        assertEquals(2, state.frames.size)
        assertEquals(BoundingBox(140, 140, 160, 160), frame(state, 1).rect)
        assertEquals(BoundingBox(340, 140, 360, 260), frame(state, 2).rect)
        assertEquals(listOf(l1, l2, l3), state.lines)
    }

    @Test
    fun `start stores session id and rejects the same frame id from another session`() {
        val l1 = line("alpha", 140, 140, 160, 160)
        val state = FrameEditSession.start(
            membership = mapOf(0 to listOf(l1)),
            lines = listOf(l1),
            imageWidth = w,
            imageHeight = h,
            handleRadiusPx = handle,
            sessionId = 7L,
        )

        assertEquals(7L, state.sessionId)
        assertTrue(FrameEditSession.isCurrentSession(state, 7L))
        assertFalse(FrameEditSession.isCurrentSession(state, 8L))
        assertFalse(FrameEditSession.isCurrentFrame(state, 8L, 0))
        assertTrue(FrameEditSession.isCurrentFrame(FrameEditSession.setBusy(state, 0), 7L, 0))
    }

    // 2
    @Test
    fun `tap selects frame`() {
        val state = start(1 to listOf(line("alpha", 140, 140, 160, 160)))
        val tapped = FrameEditSession.reduce(
            FrameEditSession.reduce(state, EditEvent.Down(150f, 150f)),
            EditEvent.Up(150f, 150f),
        )
        assertEquals(1, tapped.selectedFrameId)
        assertNull(tapped.drag)
    }

    // 3
    @Test
    fun `move drag shifts rect and membership follows`() {
        val l1 = line("alpha", 140, 140, 160, 160)
        val l2 = line("beta", 340, 140, 360, 160)
        val state = start(1 to listOf(l1), 2 to listOf(l2))

        val after = FrameEditSession.reduce(state, EditEvent.Down(150f, 150f))
        assertEquals(1, after.selectedFrameId)

        val moved = FrameEditSession.reduce(after, EditEvent.Move(310f, 150f))
        // рамка 1 (140,140,160,160) уехала на +150: (300,140,320,160) —
        // центр alpha (150,150) больше не внутри
        assertEquals(BoundingBox(300, 140, 320, 160), frame(moved, 1).rect)
        assertEquals(emptyList<OcrLine>(), FrameEditSession.memberLines(moved, 1))
        assertEquals(listOf(l2), FrameEditSession.memberLines(moved, 2))
    }

    // 4
    @Test
    fun `resize by each corner`() {
        for (corner in Corner.entries) {
            val state = start(1 to listOf(line("alpha", 140, 140, 160, 160)))
                .let { FrameEditSession.reduce(it, EditEvent.Down(150f, 150f)) }
                .let { FrameEditSession.reduce(it, EditEvent.Up(150f, 150f)) }
            // рамка: (140,140,160,160); тянем выбранную ручку наружу на 40
            val (hx, hy) = when (corner) {
                Corner.TL -> 140f to 140f
                Corner.TR -> 160f to 140f
                Corner.BL -> 140f to 160f
                Corner.BR -> 160f to 160f
            }
            val (mx, my) = when (corner) {
                Corner.TL -> 100f to 100f
                Corner.TR -> 200f to 100f
                Corner.BL -> 100f to 200f
                Corner.BR -> 200f to 200f
            }
            val down = FrameEditSession.reduce(state, EditEvent.Down(hx, hy))
            val moved = FrameEditSession.reduce(down, EditEvent.Move(mx, my))
            // механика resize: rect тянется за ручку (snap к union — в отд. тесте)
            assertEquals(
                when (corner) {
                    Corner.TL -> BoundingBox(100, 100, 160, 160)
                    Corner.TR -> BoundingBox(140, 100, 200, 160)
                    Corner.BL -> BoundingBox(100, 140, 160, 200)
                    Corner.BR -> BoundingBox(140, 140, 200, 200)
                },
                frame(moved, 1).rect,
            )
            val up = FrameEditSession.reduce(moved, EditEvent.Up(mx, my))
            assertNull(up.drag)
        }
    }

    // 5
    @Test
    fun `resize clamps to image bounds`() {
        val state = start(1 to listOf(line("alpha", 40, 40, 60, 60)))
            .let { FrameEditSession.reduce(it, EditEvent.Down(50f, 50f)) }
            .let { FrameEditSession.reduce(it, EditEvent.Up(50f, 50f)) }

        val moved = FrameEditSession.reduce(
            FrameEditSession.reduce(state, EditEvent.Down(40f, 40f)),
            EditEvent.Move(-500f, -500f),
        )
        // кламп в границы изображения (не -500)
        assertEquals(BoundingBox(0, 0, 60, 60), frame(moved, 1).rect)
        // в покое рамка остаётся там, куда её поставил пользователь
        val up = FrameEditSession.reduce(moved, EditEvent.Up(-500f, -500f))
        assertEquals(BoundingBox(0, 0, 60, 60), frame(up, 1).rect)
    }

    @Test
    fun `resize keeps user rect instead of member union`() {
        val a = line("alpha", 40, 40, 60, 60)
        val state = start(1 to listOf(a))
            .let { FrameEditSession.reduce(it, EditEvent.Down(50f, 50f)) }
            .let { FrameEditSession.reduce(it, EditEvent.Up(50f, 50f)) }
            .let { FrameEditSession.reduce(it, EditEvent.Down(60f, 60f)) }
            .let { FrameEditSession.reduce(it, EditEvent.Move(80f, 80f)) }
            .let { FrameEditSession.reduce(it, EditEvent.Up(80f, 80f)) }
        assertEquals(BoundingBox(40, 40, 80, 80), frame(state, 1).rect)
        assertEquals(listOf(a), FrameEditSession.memberLines(state, 1))
    }

    @Test
    fun `move keeps user rect instead of member union`() {
        val a = line("alpha", 100, 100, 200, 200)
        val state = start(1 to listOf(a))
            .let { FrameEditSession.reduce(it, EditEvent.Down(150f, 150f)) }
            .let { FrameEditSession.reduce(it, EditEvent.Up(150f, 150f)) }
            .let { FrameEditSession.reduce(it, EditEvent.Down(150f, 150f)) }
            .let { FrameEditSession.reduce(it, EditEvent.Move(160f, 160f)) }
            .let { FrameEditSession.reduce(it, EditEvent.Up(160f, 160f)) }
        assertEquals(BoundingBox(110, 110, 210, 210), frame(state, 1).rect)
    }

    // 6
    @Test
    fun `squash to point deletes frame`() {
        val state = start(1 to listOf(line("alpha", 100, 100, 200, 200)))
            .let { FrameEditSession.reduce(it, EditEvent.Down(150f, 150f)) }
            .let { FrameEditSession.reduce(it, EditEvent.Up(150f, 150f)) }

        val up = FrameEditSession.reduce(
            FrameEditSession.reduce(
                FrameEditSession.reduce(state, EditEvent.Down(100f, 100f)),
                EditEvent.Move(198f, 198f),
            ),
            EditEvent.Up(198f, 198f),
        )
        assertTrue(up.frames.isEmpty())
        assertNull(up.selectedFrameId)
    }

    // 7
    @Test
    fun `drag from empty creates frame`() {
        val state = start(1 to listOf(line("alpha", 140, 140, 160, 160)))
        val up = FrameEditSession.reduce(
            FrameEditSession.reduce(
                FrameEditSession.reduce(state, EditEvent.Down(600f, 600f)),
                EditEvent.Move(700f, 650f),
            ),
            EditEvent.Up(700f, 650f),
        )
        assertEquals(2, up.frames.size)
        val created = up.frames.first { it.id == -1 }
        assertEquals(BoundingBox(600, 600, 700, 650), created.rect)
        assertEquals(-1, up.selectedFrameId)
        assertEquals(-2, up.nextFrameId)
    }

    // 8
    @Test
    fun `tap on empty deselects`() {
        val state = start(1 to listOf(line("alpha", 140, 140, 160, 160)))
            .let { FrameEditSession.reduce(it, EditEvent.Down(150f, 150f)) }
            .let { FrameEditSession.reduce(it, EditEvent.Up(150f, 150f)) }
        assertEquals(1, state.selectedFrameId)

        val up = FrameEditSession.reduce(
            FrameEditSession.reduce(
                FrameEditSession.reduce(state, EditEvent.Down(700f, 700f)),
                EditEvent.Move(700f, 700f),
            ),
            EditEvent.Up(700f, 700f),
        )
        assertNull(up.selectedFrameId)
        assertEquals(1, up.frames.size) // новая рамка не создана
    }

    // 9
    @Test
    fun `cancel restores original rect`() {
        val state = start(1 to listOf(line("alpha", 140, 140, 160, 160)))
        val down = FrameEditSession.reduce(state, EditEvent.Down(150f, 150f))
        val moved = FrameEditSession.reduce(down, EditEvent.Move(400f, 400f))
        val cancelled = FrameEditSession.reduce(moved, EditEvent.Cancel)
        assertEquals(BoundingBox(140, 140, 160, 160), frame(cancelled, 1).rect)
        assertNull(cancelled.drag)
    }

    // 10
    @Test
    fun `delete frame keeps lines in pool`() {
        val l1 = line("alpha", 140, 140, 160, 160)
        val state = start(1 to listOf(l1))
        val after = FrameEditSession.deleteFrame(state, 1)
        assertTrue(after.frames.isEmpty())
        assertNull(after.selectedFrameId)
        assertEquals(listOf(l1), after.lines)
    }

    // 11
    @Test
    fun `busy frame ignores gestures`() {
        val state = start(1 to listOf(line("alpha", 140, 140, 160, 160)))
        val busy = FrameEditSession.setBusy(state, 1)
        val after = FrameEditSession.reduce(busy, EditEvent.Down(150f, 150f))
        assertNull(after.drag)
        assertNull(after.selectedFrameId)
        assertEquals(state.frames, after.frames)
    }

    // 12
    @Test
    fun `replaceLines forces membership`() {
        val l1 = line("alpha", 140, 140, 160, 160)
        val fresh = line("beta", 800, 800, 820, 820)
        val state = start(1 to listOf(l1))
        val after = FrameEditSession.replaceLines(state, 1, listOf(fresh))
        assertEquals(listOf(fresh), FrameEditSession.memberLines(after, 1))
        // Device finding 2026-11-22: старый член (центр внутри перераспознанной
        // области) уходит из пула — область объявлена новой истиной.
        assertEquals(listOf(fresh), after.lines)
        assertEquals("beta", FrameEditSession.composedText(after, 1))
    }

    // 13 — переписан 2026-11-25 (белый список + абсорбция): рамку 2 втащили
    // внутрь рамки 1 → поглощена; её прежняя строка gamma теперь вне рамок —
    // выбрасывается (рамки = белый список).
    @Test
    fun `plan after frame absorbed keeps line with container and drops unclaimed`() {
        val l1 = line("alpha", 140, 140, 160, 160)
        val l2 = line("beta", 340, 140, 360, 160)
        val l3 = line("gamma", 740, 140, 760, 160)
        val membership = mapOf(1 to listOf(l1, l2), 2 to listOf(l3))
        val state = start(1 to listOf(l1, l2), 2 to listOf(l3))

        // рамку 2 (740..760) тащим телом влево, внутрь рамки 1
        val up = FrameEditSession.reduce(
            FrameEditSession.reduce(
                FrameEditSession.reduce(state, EditEvent.Down(750f, 150f)),
                EditEvent.Move(300f, 150f),
            ),
            EditEvent.Up(300f, 150f),
        )
        assertTrue(up.frames.none { it.id == 2 }) // поглощена рамкой 1
        val plan = FrameEditSession.plan(up, membership)
        val block1 = plan.blocks.single()
        assertEquals(1, block1.id)
        assertEquals(BlockChange.UNCHANGED, block1.change)
        assertEquals(listOf(l1, l2), block1.lines)
        assertEquals(listOf(2), plan.removedIds)
    }

    // 13a — новый сценарий переноса строки (2026-11-25): чтобы отдать строку
    // другому блоку, СНАЧАЛА сжимаем рамку-источник (внутри другой рамки
    // рамка существовать не может — абсорбция), затем тащим рамку 2 на
    // освободившуюся строку.
    @Test
    fun `stealing a line requires shrinking the source frame first`() {
        val l1 = line("alpha", 140, 140, 160, 160)
        val l2 = line("beta", 340, 140, 360, 160)
        val l3 = line("gamma", 740, 140, 760, 160)
        val membership = mapOf(1 to listOf(l1, l2), 2 to listOf(l3))
        var state = start(1 to listOf(l1, l2), 2 to listOf(l3))

        // тап-выбор рамки 1, затем сжатие BR-ручкой до ширины alpha
        state = FrameEditSession.reduce(state, EditEvent.Down(150f, 150f))
        state = FrameEditSession.reduce(state, EditEvent.Up(150f, 150f))
        state = FrameEditSession.reduce(state, EditEvent.Down(350f, 155f)) // BR-ручка рамки 1
        state = FrameEditSession.reduce(state, EditEvent.Move(240f, 160f))
        state = FrameEditSession.reduce(state, EditEvent.Up(240f, 160f))

        // перетащить рамку 2 на освободившуюся beta
        state = FrameEditSession.reduce(state, EditEvent.Down(750f, 150f))
        state = FrameEditSession.reduce(state, EditEvent.Move(350f, 150f))
        state = FrameEditSession.reduce(state, EditEvent.Up(350f, 150f))

        val plan = FrameEditSession.plan(state, membership)
        val block1 = plan.blocks.first { it.id == 1 }
        val block2 = plan.blocks.first { it.id == 2 }
        assertEquals(BlockChange.CHANGED, block1.change)
        assertEquals(listOf(l1), block1.lines)
        assertEquals(BlockChange.CHANGED, block2.change)
        assertEquals(listOf(l2), block2.lines)
        assertTrue(plan.removedIds.isEmpty())
    }

    // 14
    @Test
    fun `plan with no edits is all unchanged`() {
        val l1 = line("alpha", 140, 140, 160, 160)
        val l2 = line("beta", 340, 140, 360, 160)
        val membership = mapOf(1 to listOf(l1), 2 to listOf(l2))
        val state = start(1 to listOf(l1), 2 to listOf(l2))
        val plan = FrameEditSession.plan(state, membership)
        assertEquals(2, plan.blocks.size)
        assertTrue(plan.blocks.all { it.change == BlockChange.UNCHANGED })
        assertTrue(plan.removedIds.isEmpty())
    }

    // 15 (final review C1): рамка, нарисованная за краем фото, не роняет
    // приложение при последующем переносе.
    @Test
    fun `create beyond image clamps and later move does not throw`() {
        val state = start(1 to listOf(line("alpha", 140, 140, 160, 160)))
        val up = FrameEditSession.reduce(
            FrameEditSession.reduce(
                FrameEditSession.reduce(state, EditEvent.Down(-500f, -500f)),
                EditEvent.Move(1500f, 1500f),
            ),
            EditEvent.Up(1500f, 1500f),
        )
        val created = up.frames.first { it.id == -1 }
        assertTrue(created.rect.left >= 0 && created.rect.top >= 0)
        assertTrue(created.rect.right <= w && created.rect.bottom <= h)
        val moved = FrameEditSession.reduce(
            FrameEditSession.reduce(up, EditEvent.Down(0f, 0f)),
            EditEvent.Move(500f, 500f),
        )
        val rect = frame(moved, -1).rect
        assertTrue(rect.left >= 0 && rect.top >= 0 && rect.right <= w && rect.bottom <= h)
    }

    // 16 (final review I5): повторное «распознать заново» не плодит
    // дубликаты-сироты — в пуле живёт только последнее поколение строк.
    @Test
    fun `replaceLines twice keeps only latest generation in pool`() {
        val l1 = line("alpha", 140, 140, 160, 160)
        val f1 = line("fresh1", 800, 800, 820, 820)
        val f2 = line("fresh2", 810, 810, 830, 830)
        val state = start(1 to listOf(l1))
        val once = FrameEditSession.replaceLines(state, 1, listOf(f1))
        val twice = FrameEditSession.replaceLines(once, 1, listOf(f2))
        assertEquals(listOf(f2), twice.lines)
        assertEquals(listOf(f2), FrameEditSession.memberLines(twice, 1))
    }

    // 17: в покое рамка остаётся там, куда её передвинул пользователь.
    @Test
    fun `move keeps raw rect instead of member union`() {
        val state = start(1 to listOf(line("alpha", 140, 140, 160, 160)))
        val up = FrameEditSession.reduce(
            FrameEditSession.reduce(
                FrameEditSession.reduce(state, EditEvent.Down(150f, 150f)),
                EditEvent.Move(155f, 155f),
            ),
            EditEvent.Up(155f, 155f),
        )
        assertEquals(BoundingBox(145, 145, 165, 165), frame(up, 1).rect)
    }

    // 18: растяжка-слияние сохраняет прямоугольник пользователя,
    // а обе строки остаются членами по центрам.
    @Test
    fun `resize merge keeps raw rect and captures both members`() {
        val l1 = line("alpha", 140, 140, 160, 160)
        val l2 = line("beta", 340, 140, 360, 160)
        val state = start(1 to listOf(l1), 2 to listOf(l2))
        val selected = FrameEditSession.reduce(
            FrameEditSession.reduce(state, EditEvent.Down(150f, 150f)),
            EditEvent.Up(150f, 150f),
        )
        val up = FrameEditSession.reduce(
            FrameEditSession.reduce(
                FrameEditSession.reduce(selected, EditEvent.Down(160f, 160f)),
                EditEvent.Move(400f, 200f),
            ),
            EditEvent.Up(400f, 200f),
        )
        assertEquals(BoundingBox(140, 140, 400, 200), frame(up, 1).rect)
        assertEquals(listOf(l1, l2), FrameEditSession.memberLines(up, 1))
    }

    // 19 (final review C2): перераспознанное членство переживает второй сеанс —
    // start(forced) строит forced-рамку, форс выигрывает предпросмотр у геометрии,
    // коммит без правок = UNCHANGED; мусор вне рамок выбрасывается
    // (рамки = белый список, решение пользователя 2026-11-25).
    @Test
    fun `start with forced map preserves re-recognized membership`() {
        val f1 = line("f1", 100, 100, 150, 110)
        val f2 = line("f2", 100, 130, 150, 140)
        val fresh = listOf(f1, f2)
        val garbage = line("garbage", 100, 105, 150, 135) // центр внутри union(fresh)
        val membership = mapOf(1 to fresh)
        val state = FrameEditSession.start(
            membership = membership,
            forced = mapOf(1 to fresh),
            lines = fresh + garbage,
            imageWidth = 1000,
            imageHeight = 1000,
            handleRadiusPx = handle,
        )
        val fr = state.frames.single()
        assertEquals(1, fr.id)
        assertEquals(fresh, fr.forcedLines)
        assertEquals(f1.bbox.union(f2.bbox), fr.rect)
        // форс выигрывает предпросмотр: мусор с центром внутри rect не член
        assertEquals(fresh, FrameEditSession.memberLines(state, 1))
        val plan = FrameEditSession.plan(state, membership)
        val block = plan.blocks.first { it.id == 1 }
        assertEquals(BlockChange.UNCHANGED, block.change)
        assertEquals(fresh, block.lines)
        assertTrue(plan.blocks.none { it.lines == listOf(garbage) }) // не воскрешается
        assertTrue(plan.removedIds.isEmpty())
    }

    // 20 — device finding (2026-11-22): перераспознанная область — новая
    // истина; старые строки внутри рамки уходят из пула, а не воскресают
    // сиротами на «Готово».
    @Test
    fun `replaceLines consumes old lines inside the frame rect`() {
        val a = line("a", 10, 10, 50, 50)
        val g = line("g", 20, 20, 40, 40) // центр (30,30) внутри rect рамки 1
        val b = line("b", 200, 200, 250, 250)
        val state = FrameEditSession.start(
            membership = mapOf(1 to listOf(a), 2 to listOf(b)),
            lines = listOf(a, g, b),
            imageWidth = w, imageHeight = h, handleRadiusPx = handle,
        )
        val fresh = listOf(line("fresh", 12, 12, 48, 48))
        val updated = FrameEditSession.replaceLines(state, 1, fresh)
        val poolTexts = updated.lines.map { it.text }
        assertFalse(poolTexts.contains("a")) // центр внутри перераспознанной области
        assertFalse(poolTexts.contains("g")) // мусор области не воскреснет сиротой
        assertTrue(poolTexts.contains("b")) // соседняя рамка не тронута
        assertTrue(poolTexts.contains("fresh"))
        assertEquals(listOf(b), FrameEditSession.memberLines(updated, 2))
    }

    // 21 — device finding 1 (2026-11-22): кнопка «+ рамка» для тех, кто не
    // нашёл жест «потянуть от пустого места».
    @Test
    fun `addDefaultFrame creates centered selectable frame with temp id`() {
        val state = FrameEditSession.start(
            membership = emptyMap(), lines = emptyList(),
            imageWidth = w, imageHeight = h, handleRadiusPx = handle,
        )
        val updated = FrameEditSession.addDefaultFrame(state)
        val fr = updated.frames.single()
        assertEquals(-1, fr.id)
        assertNull(fr.forcedLines)
        // центрированная треть изображения (1000 / 3 = 333)
        assertEquals(BoundingBox(333, 333, 666, 666), fr.rect)
        assertEquals(-1, updated.selectedFrameId)
        assertEquals(-2, updated.nextFrameId)
    }

    @Test
    fun `empty session can add frame and fill it with forced lines`() {
        val empty = FrameEditSession.start(
            membership = emptyMap(), lines = emptyList(),
            imageWidth = w, imageHeight = h, handleRadiusPx = handle,
        )
        val added = FrameEditSession.addDefaultFrame(empty)
        val fresh = listOf(line("հայերեն", 350, 350, 600, 380))
        val updated = FrameEditSession.replaceLines(added, -1, fresh)
        assertEquals(fresh, FrameEditSession.memberLines(updated, -1))
        assertEquals(fresh, updated.lines)
        assertEquals("հայերեն", FrameEditSession.composedText(updated, -1))
    }

    // 22 — device round 3 (2026-11-25), решение пользователя: рамок внутри
    // рамок не бывает — после жеста вложенные рамки поглощаются.
    @Test
    fun `create big frame over tiny absorbs the tiny frame`() {
        val a = line("a", 150, 150, 250, 170)
        var state = start(1 to listOf(a))
        state = FrameEditSession.reduce(state, EditEvent.Down(100f, 100f)) // пусто → Create
        state = FrameEditSession.reduce(state, EditEvent.Move(900f, 900f))
        state = FrameEditSession.reduce(state, EditEvent.Up(900f, 900f))
        // осталась только большая рамка; строка a захвачена по центру
        val fr = state.frames.single()
        assertEquals(-1, fr.id)
        assertEquals(BoundingBox(100, 100, 900, 900), fr.rect)
        assertEquals(-1, state.selectedFrameId)
        assertEquals(listOf(a), FrameEditSession.memberLines(state, -1))
    }

    // 23 — растянули рамку 1 так, что она накрыла рамку 2.
    @Test
    fun `resize covering absorbs covered frame`() {
        val a = line("a", 100, 100, 200, 120)
        val b = line("b", 600, 100, 700, 120)
        var state = start(1 to listOf(a), 2 to listOf(b))
        // ручка resize доступна только выбранной рамке: сначала тап-выбор
        state = FrameEditSession.reduce(state, EditEvent.Down(150f, 110f))
        state = FrameEditSession.reduce(state, EditEvent.Up(150f, 110f))
        state = FrameEditSession.reduce(state, EditEvent.Down(200f, 120f)) // BR-ручка рамки 1
        state = FrameEditSession.reduce(state, EditEvent.Move(750f, 130f))
        state = FrameEditSession.reduce(state, EditEvent.Up(750f, 130f))
        // рамка 2 поглощена; остаётся прямоугольник пользователя (100,100,750,130)
        val fr = state.frames.single()
        assertEquals(1, fr.id)
        assertEquals(BoundingBox(100, 100, 750, 130), fr.rect)
        assertEquals(1, state.selectedFrameId)
        assertEquals(listOf(a, b), FrameEditSession.memberLines(state, 1))
    }

    // 24 — втащили маленькую рамку внутрь большой — поглощается ТА, что
    // перетащили; выделение снимается.
    @Test
    fun `move small frame into big absorbs the moved frame`() {
        val a = line("a", 100, 100, 400, 300)
        val b = line("b", 600, 600, 700, 620)
        var state = start(1 to listOf(a), 2 to listOf(b))
        state = FrameEditSession.reduce(state, EditEvent.Down(650f, 610f)) // тело рамки 2
        state = FrameEditSession.reduce(state, EditEvent.Move(150f, 150f))
        state = FrameEditSession.reduce(state, EditEvent.Up(150f, 150f))
        // рамка 2 внутри рамки 1 → поглощена; строки остаются в пуле
        assertEquals(1, state.frames.single().id)
        assertNull(state.selectedFrameId)
        assertTrue(state.lines.contains(b))
    }

    // 25 — частичное перекрытие: обе рамки остаются.
    @Test
    fun `partial overlap keeps both frames`() {
        val a = line("a", 100, 100, 200, 120)
        val b = line("b", 300, 100, 400, 120)
        var state = start(1 to listOf(a), 2 to listOf(b))
        state = FrameEditSession.reduce(state, EditEvent.Down(350f, 110f)) // тело рамки 2
        state = FrameEditSession.reduce(state, EditEvent.Move(240f, 110f))
        state = FrameEditSession.reduce(state, EditEvent.Up(240f, 110f))
        // rect рамки 2 = (190,100,290,120) — перекрытие без вложенности
        assertEquals(2, state.frames.size)
        assertEquals(2, state.selectedFrameId)
    }

    // 26 — равные прямоугольники: детерминированно поглощаем более позднюю.
    @Test
    fun `equal rect absorbs the later frame`() {
        val a = line("a", 100, 100, 200, 120)
        val b = line("b", 100, 100, 200, 120) // union совпадает с рамкой 1
        val c = line("c", 500, 500, 600, 520)
        var state = start(1 to listOf(a), 2 to listOf(b), 3 to listOf(c))
        // нулевой жест на рамке 3 запускает абсорбцию по всем рамкам
        state = FrameEditSession.reduce(state, EditEvent.Down(550f, 510f))
        state = FrameEditSession.reduce(state, EditEvent.Up(550f, 510f))
        val ids = state.frames.map { it.id }
        assertEquals(listOf(1, 3), ids)
        assertEquals(3, state.selectedFrameId)
    }

    // M2 — предпросмотр исключает форс-строки соседей
    @Test
    fun `preview excludes forced lines of other frames`() {
        val a = line("a", 150, 150, 170, 170)
        val b = line("b", 600, 100, 700, 120)
        val state = FrameEditSession.start(
            membership = mapOf(1 to listOf(a), 2 to listOf(a, b)),
            forced = mapOf(1 to listOf(a)),
            lines = listOf(a, b),
            imageWidth = 1000,
            imageHeight = 1000,
            handleRadiusPx = handle,
        )
        assertEquals(listOf(b), FrameEditSession.memberLines(state, 2))
        assertEquals(listOf(a), FrameEditSession.memberLines(state, 1))
    }
}

class FrameEditSessionPersistenceTest {
    private fun line(text: String, l: Int, t: Int, r: Int, b: Int) =
        OcrLine(text, 90, BoundingBox(l, t, r, b))

    @Test
    fun `start keeps the user rect and dirty flag`() {
        val a = line("alpha", 40, 40, 60, 60)
        val state = FrameEditSession.start(
            membership = mapOf(1 to listOf(a)),
            lines = listOf(a),
            imageWidth = 1000,
            imageHeight = 1000,
            handleRadiusPx = 30f,
            rects = mapOf(1 to BoundingBox(10, 10, 90, 90)),
            dirty = setOf(1),
        )
        val frame = state.frames.single()
        assertEquals(BoundingBox(10, 10, 90, 90), frame.rect)
        assertTrue(frame.dirty)
    }

    @Test
    fun `move sets dirty and replaceLines clears it`() {
        val a = line("alpha", 40, 40, 60, 60)
        val start = FrameEditSession.start(
            membership = mapOf(1 to listOf(a)),
            lines = listOf(a),
            imageWidth = 1000,
            imageHeight = 1000,
            handleRadiusPx = 30f,
        )
        val moved = FrameEditSession.reduce(start, EditEvent.Down(50f, 50f))
            .let { FrameEditSession.reduce(it, EditEvent.Move(55f, 55f)) }
            .let { FrameEditSession.reduce(it, EditEvent.Up(55f, 55f)) }
        val frame = moved.frames.single()
        assertEquals(BoundingBox(45, 45, 65, 65), frame.rect)
        assertTrue(frame.dirty)

        val cleared = FrameEditSession.replaceLines(moved, 1, listOf(a))
        assertFalse(cleared.frames.single().dirty)
    }
}
