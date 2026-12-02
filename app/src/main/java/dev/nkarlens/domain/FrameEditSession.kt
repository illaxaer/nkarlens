package dev.nkarlens.domain

import dev.nkarlens.ocr.BoundingBox
import dev.nkarlens.ocr.OcrLine
import kotlin.math.min
import kotlin.math.max

/**
 * События жестов редактора рамок. Координаты — image-space (Float).
 */
sealed interface EditEvent {
    data class Down(val x: Float, val y: Float) : EditEvent
    data class Move(val x: Float, val y: Float) : EditEvent
    data class Up(val x: Float, val y: Float) : EditEvent
    data object Cancel : EditEvent
}

/** Углы рамки для resize-ручек. */
enum class Corner { TL, TR, BL, BR }

/**
 * Активный жест. Move/Resize несут originalRect для восстановления по Cancel.
 */
sealed interface Drag {
    data class Move(
        val startFrameId: Int,
        val grabDx: Float,
        val grabDy: Float,
        val originalRect: BoundingBox,
    ) : Drag

    data class Resize(
        val startFrameId: Int,
        val corner: Corner,
        val originalRect: BoundingBox,
    ) : Drag

    data class Create(
        val tempId: Int,
        val startX: Float,
        val startY: Float,
        val rect: BoundingBox,
    ) : Drag
}

/**
 * Состояние сеанса правки рамок. Чистые данные без Android:
 * ViewModel сводит жесты через [FrameEditSession.reduce], вид только рисует.
 */
data class FrameEditState(
    val active: Boolean = false,
    /** Identity of the edit session; frame ids are only unique within it. */
    val sessionId: Long = 0L,
    val imageWidth: Int = 0,
    val imageHeight: Int = 0,
    /** Пул строк сеанса: членство рамок живёт по центрам этих строк. */
    val lines: List<OcrLine> = emptyList(),
    /** Селекторные прямоугольники. В покое вид рисует union членов. */
    val frames: List<EditFrame> = emptyList(),
    val selectedFrameId: Int? = null,
    /** Рамка, на которой идёт «распознать заново»: жесты на ней игнорируются. */
    val busyFrameId: Int? = null,
    val handleRadiusPx: Float = 0f,
    val drag: Drag? = null,
    /** Временные id новых рамок: −1, −2, … (Ruling 6). */
    val nextFrameId: Int = -1,
)

/**
 * Редьюсер сеанса правки рамок (чистая JVM-логика).
 *
 * Правила соответствуют дизайну §«Режим правки» и плану Task 5:
 * ручка → Resize, тело → выбор + Move, пустое → Create (фиксация на Up),
 * сжатие < 4 px → удаление, кламп к границам изображения, Cancel откатывает.
 */
object FrameEditSession {

    private const val MIN_SIZE_PX = 4

    fun start(
        membership: Map<Int, List<OcrLine>>,
        forced: Map<Int, List<OcrLine>> = emptyMap(),
        lines: List<OcrLine>,
        imageWidth: Int,
        imageHeight: Int,
        handleRadiusPx: Float,
        sessionId: Long = 0L,
    ): FrameEditState = FrameEditState(
        active = true,
        sessionId = sessionId,
        imageWidth = imageWidth,
        imageHeight = imageHeight,
        lines = lines,
        // Final review C2: forced-рамки (перераспознанные) переживают сеанс —
        // rect от форс-строк, форс-членство сохраняется.
        frames = membership.map { (id, ls) ->
            val f = forced[id]
            EditFrame(id, unionOf(f ?: ls), f)
        },
        handleRadiusPx = handleRadiusPx,
    )

    fun reduce(state: FrameEditState, event: EditEvent): FrameEditState = when (event) {
        is EditEvent.Down -> onDown(state, event)
        is EditEvent.Move -> onMove(state, event)
        is EditEvent.Up -> onUp(state, event)
        EditEvent.Cancel -> onCancel(state)
    }

    fun deleteFrame(state: FrameEditState, frameId: Int): FrameEditState = state.copy(
        frames = state.frames.filterNot { it.id == frameId },
        selectedFrameId = null,
    )

    // Device finding 1 (2026-11-22): рамка по кнопке — центрированная треть
    // изображения, сразу выделена; дальше пользователь тащит/растягивает её
    // на место. Временный отрицательный id (Ruling 6).
    fun addDefaultFrame(state: FrameEditState): FrameEditState {
        if (!state.active || state.imageWidth <= 0 || state.imageHeight <= 0) return state
        val left = state.imageWidth / 3
        val top = state.imageHeight / 3
        val rect = BoundingBox(
            left = left,
            top = top,
            right = left + state.imageWidth / 3,
            bottom = top + state.imageHeight / 3,
        )
        val id = state.nextFrameId
        return state.copy(
            frames = state.frames + EditFrame(id = id, rect = rect),
            selectedFrameId = id,
            nextFrameId = id - 1,
        )
    }

    fun replaceLines(state: FrameEditState, frameId: Int, fresh: List<OcrLine>): FrameEditState {
        // Final review I5: прежнее поколение forced-строк уходит из пула —
        // повторное «распознать заново» не плодит дубликаты-сироты.
        // Device finding (2026-11-22): перераспознанная область — новая
        // истина: все старые строки с центром внутри рамки тоже уходят из
        // пула, чтобы мусор не воскресал сиротами на «Готово» и не рисовался
        // серым внутри рамки. Форс-члены соседних рамок не страдают: их
        // членство живёт в forcedLines самой рамки, а не в пуле.
        val target = state.frames.firstOrNull { it.id == frameId } ?: return state
        val oldForced = target.forcedLines.orEmpty()
        val updated = state.frames.map {
            if (it.id == frameId) it.copy(forcedLines = fresh) else it
        }
        val rect = target.rect
        val pool = state.lines.filterNot { line ->
            line in oldForced ||
                (rect.left <= line.bbox.centerX && line.bbox.centerX < rect.right &&
                    rect.top <= line.bbox.centerY && line.bbox.centerY < rect.bottom)
        }
        return state.copy(frames = updated, lines = (pool + fresh).distinct())
    }

    fun setBusy(state: FrameEditState, frameId: Int?): FrameEditState =
        state.copy(busyFrameId = frameId)

    /** True while [sessionId] is the active edit session. */
    fun isCurrentSession(state: FrameEditState, sessionId: Long): Boolean =
        state.active && state.sessionId == sessionId

    /** True while both the session and the busy frame are still current. */
    fun isCurrentFrame(state: FrameEditState, sessionId: Long, frameId: Int): Boolean =
        isCurrentSession(state, sessionId) && state.busyFrameId == frameId

    /** Предпросмотр состава: forced-строки или строки с центром внутри rect. */
    fun memberLines(state: FrameEditState, frameId: Int): List<OcrLine> {
        val frame = state.frames.firstOrNull { it.id == frameId } ?: return emptyList()
        val forced = frame.forcedLines
        if (forced != null) return forced
        val rect = frame.rect
        val othersForced = state.frames.filter { it.id != frameId }
            .flatMap { it.forcedLines ?: emptyList() }.toSet()
        return state.lines.filterNot { it in othersForced }.filter {
            rect.left <= it.bbox.centerX && it.bbox.centerX < rect.right &&
                rect.top <= it.bbox.centerY && it.bbox.centerY < rect.bottom
        }
    }

    /** Составленный текст рамки: члены, отсортированные (top, left), join "\\n". */
    fun composedText(state: FrameEditState, frameId: Int): String? {
        val frame = state.frames.firstOrNull { it.id == frameId } ?: return null
        val members = memberLines(state, frameId)
        if (members.isEmpty()) return ""
        return members.sortedWith(compareBy({ it.bbox.top }, { it.bbox.left }))
            .joinToString("\n") { it.text }
    }

    fun plan(state: FrameEditState, existing: Map<Int, List<OcrLine>>): EditPlan =
        BlockEditPlanner.plan(state.frames, state.lines, existing)

    // --- reduce internals -------------------------------------------------

    private fun onDown(state: FrameEditState, e: EditEvent.Down): FrameEditState {
        if (state.drag != null) return state
        val hit = hitFrame(state.frames, e.x, e.y)
        // Рамка в busy игнорирует жесты (Review Focus: «распознаётся…»).
        if (hit != null && hit.id == state.busyFrameId) return state
        // Ручка выбранной рамки имеет приоритет над телом.
        val selected = state.frames.firstOrNull { it.id == state.selectedFrameId }
        if (selected != null && selected.id != state.busyFrameId) {
            handleCorner(selected.rect, e.x, e.y, state.handleRadiusPx)?.let { corner ->
                return state.copy(drag = Drag.Resize(selected.id, corner, selected.rect))
            }
        }
        if (hit != null) {
            return state.copy(
                selectedFrameId = hit.id,
                drag = Drag.Move(
                    startFrameId = hit.id,
                    grabDx = e.x - hit.rect.left,
                    grabDy = e.y - hit.rect.top,
                    originalRect = hit.rect,
                ),
            )
        }
        return state.copy(
            drag = Drag.Create(
                tempId = state.nextFrameId,
                // Final review C1: события из letterbox-полей клампим в
                // границы изображения — рамка не может родиться за фото.
                startX = e.x.coerceIn(0f, state.imageWidth.toFloat()),
                startY = e.y.coerceIn(0f, state.imageHeight.toFloat()),
                rect = pointRect(
                    e.x.coerceIn(0f, state.imageWidth.toFloat()),
                    e.y.coerceIn(0f, state.imageHeight.toFloat()),
                ),
            ),
        )
    }

    private fun onMove(state: FrameEditState, e: EditEvent.Move): FrameEditState {
        val drag = state.drag ?: return state
        return when (drag) {
            is Drag.Move -> {
                val width = drag.originalRect.width
                val height = drag.originalRect.height
                // Final review C1: maxOf(0, …) — защита от рамки шире
                // изображения (иначе coerceIn бросает на пустом диапазоне).
                val left = (e.x - drag.grabDx).toInt().coerceIn(0, maxOf(0, state.imageWidth - width))
                val top = (e.y - drag.grabDy).toInt().coerceIn(0, maxOf(0, state.imageHeight - height))
                val rect = BoundingBox(left, top, left + width, top + height)
                state.copy(frames = state.frames.withRect(drag.startFrameId, rect))
            }
            is Drag.Resize -> {
                val o = drag.originalRect
                val x = e.x.coerceIn(0f, state.imageWidth.toFloat()).toInt()
                val y = e.y.coerceIn(0f, state.imageHeight.toFloat()).toInt()
                val rect = when (drag.corner) {
                    Corner.TL -> BoundingBox(x, y, o.right, o.bottom)
                    Corner.TR -> BoundingBox(o.left, y, x, o.bottom)
                    Corner.BL -> BoundingBox(x, o.top, o.right, y)
                    Corner.BR -> BoundingBox(o.left, o.top, x, y)
                }.normalized()
                state.copy(frames = state.frames.withRect(drag.startFrameId, rect))
            }
            is Drag.Create -> state.copy(
                // Final review C1: rubber-rect живёт внутри изображения.
                drag = drag.copy(
                    rect = normalized(
                        drag.startX,
                        drag.startY,
                        e.x.coerceIn(0f, state.imageWidth.toFloat()),
                        e.y.coerceIn(0f, state.imageHeight.toFloat()),
                    ),
                ),
            )
        }
    }

    private fun onUp(state: FrameEditState, e: EditEvent.Up): FrameEditState {
        val drag = state.drag ?: return state
        return when (drag) {
            is Drag.Move -> absorbContained(snapToMembers(state.copy(drag = null), drag.startFrameId))
            is Drag.Resize -> {
                val frame = state.frames.firstOrNull { it.id == drag.startFrameId }
                if (frame != null &&
                    frame.rect.width < MIN_SIZE_PX && frame.rect.height < MIN_SIZE_PX
                ) {
                    state.copy(
                        frames = state.frames.filterNot { it.id == drag.startFrameId },
                        selectedFrameId = null,
                        drag = null,
                    )
                } else {
                    absorbContained(snapToMembers(state.copy(drag = null), drag.startFrameId))
                }
            }
            is Drag.Create -> {
                val r = drag.rect
                if (r.width < MIN_SIZE_PX || r.height < MIN_SIZE_PX) {
                    // Тап по пустому месту — просто снять выделение.
                    state.copy(selectedFrameId = null, drag = null)
                } else {
                    absorbContained(
                        state.copy(
                            frames = state.frames + EditFrame(drag.tempId, r),
                            selectedFrameId = drag.tempId,
                            nextFrameId = state.nextFrameId - 1,
                            drag = null,
                        ),
                    )
                }
            }
        }
    }

    private fun onCancel(state: FrameEditState): FrameEditState {
        val drag = state.drag ?: return state
        return when (drag) {
            is Drag.Move -> state.copy(
                frames = state.frames.withRect(drag.startFrameId, drag.originalRect),
                drag = null,
            )
            is Drag.Resize -> state.copy(
                frames = state.frames.withRect(drag.startFrameId, drag.originalRect),
                drag = null,
            )
            is Drag.Create -> state.copy(drag = null)
        }
    }

    // --- helpers ----------------------------------------------------------

    /**
     * Final review I3: в покое селекторный rect снапится к union членов —
     * видимые ручки, hit-test и отрисовка совпадают. Forced-рамки не
     * снапим (их состав фиксирован, rect — выбор пользователя); пустые
     * рамки не снапим (нечему прилипать).
     */
    private fun snapToMembers(state: FrameEditState, frameId: Int): FrameEditState {
        val frame = state.frames.firstOrNull { it.id == frameId } ?: return state
        if (frame.forcedLines != null) return state
        val members = state.lines.filter {
            frame.rect.left <= it.bbox.centerX && it.bbox.centerX < frame.rect.right &&
                frame.rect.top <= it.bbox.centerY && it.bbox.centerY < frame.rect.bottom
        }
        if (members.isEmpty()) return state
        return state.copy(frames = state.frames.withRect(frameId, unionOf(members)))
    }

    /**
     * Решение пользователя 2026-11-25 (device round 3): рамок внутри рамок
     * не бывает. После жеста (Up) рамка, целиком лежащая внутри другой,
     * поглощается: удаляется, её строки остаются в пуле и достаются
     * объемлющей рамке по центрам. Forced-рамки тоже поглощаются (свежие
     * строки остаются в пуле). Поглощённая выбранная рамка снимает
     * выделение. Равные прямоугольники (с жестов недостижимы) —
     * детерминированно поглощаем более позднюю по списку.
     */
    private fun absorbContained(state: FrameEditState): FrameEditState {
        if (state.frames.size < 2) return state
        val kept = state.frames.filterIndexed { index, frame ->
            state.frames.none { other ->
                if (other === frame) return@none false
                // other целиком содержит frame → frame поглощается…
                if (!containsRect(other.rect, frame.rect)) return@none false
                // …кроме случая равных прямоугольников: тогда поглощаем
                // только более позднюю по списку.
                if (containsRect(frame.rect, other.rect)) {
                    state.frames.indexOf(other) < index
                } else {
                    true
                }
            }
        }
        if (kept.size == state.frames.size) return state
        val keptIds = kept.map { it.id }.toSet()
        val selected = state.selectedFrameId
        val selectedAbsorbed = selected != null && selected !in keptIds
        return state.copy(
            frames = kept,
            selectedFrameId = if (selectedAbsorbed) null else state.selectedFrameId,
        )
    }

    /** Целиком внутри (границы включительно). */
    private fun containsRect(outer: BoundingBox, inner: BoundingBox): Boolean =
        outer.left <= inner.left && inner.right <= outer.right &&
            outer.top <= inner.top && inner.bottom <= outer.bottom

    private fun hitFrame(frames: List<EditFrame>, x: Float, y: Float): EditFrame? =
        frames.filter { f ->
            f.rect.left <= x && x <= f.rect.right && f.rect.top <= y && y <= f.rect.bottom
        }.minByOrNull { it.rect.width * it.rect.height }

    private fun handleCorner(
        rect: BoundingBox,
        x: Float,
        y: Float,
        radius: Float,
    ): Corner? {
        val r2 = radius * radius
        return Corner.entries
            .map { corner ->
                val (cx, cy) = when (corner) {
                    Corner.TL -> rect.left.toFloat() to rect.top.toFloat()
                    Corner.TR -> rect.right.toFloat() to rect.top.toFloat()
                    Corner.BL -> rect.left.toFloat() to rect.bottom.toFloat()
                    Corner.BR -> rect.right.toFloat() to rect.bottom.toFloat()
                }
                val dx = x - cx
                val dy = y - cy
                corner to dx * dx + dy * dy
            }
            .filter { it.second <= r2 }
            .minByOrNull { it.second }
            ?.first
    }

    private fun pointRect(x: Float, y: Float): BoundingBox {
        val ix = x.toInt()
        val iy = y.toInt()
        return BoundingBox(ix, iy, ix, iy)
    }

    private fun normalized(l: Float, t: Float, r: Float, b: Float): BoundingBox = BoundingBox(
        min(l, r).toInt(), min(t, b).toInt(), max(l, r).toInt(), max(t, b).toInt(),
    )

    private fun unionOf(lines: List<OcrLine>): BoundingBox = lines
        .map { it.bbox }
        .reduce { acc, box -> acc.union(box) }

    private fun List<EditFrame>.withRect(id: Int, rect: BoundingBox): List<EditFrame> =
        map { if (it.id == id) it.copy(rect = rect) else it }
}

private fun BoundingBox.normalized(): BoundingBox = BoundingBox(
    min(left, right), min(top, bottom), max(left, right), max(top, bottom),
)
