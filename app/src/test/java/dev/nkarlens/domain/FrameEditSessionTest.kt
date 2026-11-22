package dev.nkarlens.domain

import dev.nkarlens.ocr.BoundingBox
import dev.nkarlens.ocr.OcrLine
import org.junit.Assert.assertEquals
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
            val up = FrameEditSession.reduce(moved, EditEvent.Up(mx, my))
            assertEquals(
                when (corner) {
                    Corner.TL -> BoundingBox(100, 100, 160, 160)
                    Corner.TR -> BoundingBox(140, 100, 200, 160)
                    Corner.BL -> BoundingBox(100, 140, 160, 200)
                    Corner.BR -> BoundingBox(140, 140, 200, 200)
                },
                frame(up, 1).rect,
            )
            assertNull(up.drag)
        }
    }

    // 5
    @Test
    fun `resize clamps to image bounds`() {
        val state = start(1 to listOf(line("alpha", 40, 40, 60, 60)))
            .let { FrameEditSession.reduce(it, EditEvent.Down(50f, 50f)) }
            .let { FrameEditSession.reduce(it, EditEvent.Up(50f, 50f)) }

        val up = FrameEditSession.reduce(
            FrameEditSession.reduce(
                FrameEditSession.reduce(state, EditEvent.Down(40f, 40f)),
                EditEvent.Move(-500f, -500f),
            ),
            EditEvent.Up(-500f, -500f),
        )
        assertEquals(BoundingBox(0, 0, 60, 60), frame(up, 1).rect)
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
        assertTrue(after.lines.containsAll(listOf(l1, fresh)))
        assertEquals("beta", FrameEditSession.composedText(after, 1))
    }

    // 13
    @Test
    fun `plan commit of moved line marks both blocks changed`() {
        val l1 = line("alpha", 140, 140, 160, 160)
        val l2 = line("beta", 340, 140, 360, 160)
        val l3 = line("gamma", 740, 140, 760, 160)
        val membership = mapOf(1 to listOf(l1, l2), 2 to listOf(l3))
        val state = start(1 to listOf(l1, l2), 2 to listOf(l3))

        // рамка 2 (740..760) тащим телом влево: захват beta (центр 350)
        val up = FrameEditSession.reduce(
            FrameEditSession.reduce(
                FrameEditSession.reduce(state, EditEvent.Down(750f, 150f)),
                EditEvent.Move(360f, 150f),
            ),
            EditEvent.Up(360f, 150f),
        )
        val plan = FrameEditSession.plan(up, membership)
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
}
