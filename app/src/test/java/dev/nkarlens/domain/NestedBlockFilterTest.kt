package dev.nkarlens.domain

import dev.nkarlens.ocr.BoundingBox
import dev.nkarlens.ocr.OcrBlock
import dev.nkarlens.ocr.OcrLine
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Round 4 (2026-11-25): рамки-вложения сливаются, а не выбрасываются.
 * Обрезки фраз — дополнительные слова реальных строк (десктоп-доказательство
 * на IMG20261121123813), выбрасывание теряло текст («և»).
 */
class NestedBlockFilterTest {
    private fun line(text: String, l: Int, t: Int, r: Int, b: Int) =
        OcrLine(text, 90, BoundingBox(l, t, r, b))

    @Test
    fun `nested block merges into container in reading order`() {
        val container = OcrBlock.fromLines(
            listOf(
                line("տեքստ", 100, 100, 400, 140),
                line("վերջ", 100, 200, 400, 240)
            )
        )
        val nested = OcrBlock.fromLines(listOf(line("ր", 200, 110, 210, 130)))

        val result = NestedBlockFilter.filter(listOf(container, nested))

        assertEquals(1, result.size)
        assertEquals(listOf("տեքստ", "ր", "վերջ"), result[0].lines.map { it.text })
    }

    @Test
    fun `complementary row fragments merge in reading order`() {
        // Реальный ряд с фото: կրթական նորարարությունն ու անձամբ —
        // «ու» вырезан детектором в отдельный блок внутри контейнера.
        val container = OcrBlock.fromLines(
            listOf(
                line("կրթական", 560, 983, 968, 1081),
                line("նորարարությունն", 1061, 980, 1811, 1109),
                line("անձամբ", 2104, 1014, 2461, 1136)
            )
        )
        val fragment = OcrBlock.fromLines(listOf(line("ու", 1903, 1018, 2014, 1101)))

        val result = NestedBlockFilter.filter(listOf(container, fragment))

        assertEquals(1, result.size)
        assertEquals(
            listOf("կրթական", "նորարարությունն", "ու", "անձամբ"),
            result[0].lines.map { it.text }
        )
    }

    @Test
    fun `single-char block merges instead of dropping`() {
        // «և» — реальный союз; прежнее правило выбрасывало его и теряло слово.
        val container = OcrBlock.fromLines(
            listOf(
                line("սովորելու", 1858, 1184, 2264, 1299),
                line("փորձառությունը", 539, 1239, 2474, 1390)
            )
        )
        val ew = OcrBlock.fromLines(listOf(line("և", 2386, 1209, 2457, 1286)))

        val result = NestedBlockFilter.filter(listOf(container, ew))

        assertEquals(1, result.size)
        assertEquals(
            listOf("սովորելու", "և", "փորձառությունը"),
            result[0].lines.map { it.text }
        )
    }

    @Test
    fun `standalone single-char block is kept`() {
        val solo = OcrBlock.fromLines(listOf(line("և", 700, 700, 710, 720)))

        val result = NestedBlockFilter.filter(listOf(solo))

        assertEquals(listOf(solo), result)
    }

    @Test
    fun `single-char block outside other blocks is kept`() {
        val big = OcrBlock.fromLines(listOf(line("մեծ", 100, 100, 400, 140)))
        val far = OcrBlock.fromLines(listOf(line("ր", 900, 900, 910, 920)))

        val result = NestedBlockFilter.filter(listOf(big, far))

        assertEquals(2, result.size)
    }

    @Test
    fun `partially overlapping single-char block is kept`() {
        val big = OcrBlock.fromLines(listOf(line("մեծ", 100, 100, 400, 140)))
        val partial = OcrBlock.fromLines(listOf(line("ր", 380, 120, 420, 135)))

        val result = NestedBlockFilter.filter(listOf(big, partial))

        assertEquals(2, result.size)
    }

    @Test
    fun `near-contained item column merges into numeric table at receipt scale`() {
        // DSC_0036, photo long side 2000: numeric columns form block
        // [177,729,1251,3382], item names [157,763,645,1624]. Left edge is
        // 20 px outside — almost contained, must merge instead of duplicating.
        val numeric = OcrBlock.fromLines(
            listOf(line("Քանակ Գին Գումար", 177, 729, 1251, 3382))
        )
        val items = OcrBlock.fromLines(
            listOf(line("Անվանումը", 157, 763, 645, 1624))
        )

        val result = NestedBlockFilter.filter(listOf(numeric, items))

        assertEquals(1, result.size)
        assertEquals(
            setOf("Քանակ Գին Գումար", "Անվանումը"),
            result[0].lines.map { it.text }.toSet()
        )
    }

    @Test
    fun `near-containment tolerance scales with photo size`() {
        // Same block pair at long side 960 (половина координат): left offset
        // 10 px must still merge, иначе на телефоне с другим масштабом
        // колонка снова дублируется.
        val numeric = OcrBlock.fromLines(
            listOf(line("Քանակ Գին Գումար", 88, 364, 625, 1691))
        )
        val items = OcrBlock.fromLines(
            listOf(line("Անվանումը", 78, 381, 322, 812))
        )

        val result = NestedBlockFilter.filter(listOf(numeric, items))

        assertEquals(1, result.size)
    }

    @Test
    fun `block outside tolerance is not merged`() {
        // Сдвиг 40 px при масштабе 2000 — уже заметно больше допуска
        // (~21 px): это отдельная колонка, а не почти-вложенный обрезок.
        val numeric = OcrBlock.fromLines(
            listOf(line("Քանակ Գին Գումար", 177, 729, 1251, 3382))
        )
        val shifted = OcrBlock.fromLines(
            listOf(line("Անվանումը", 137, 763, 645, 1624))
        )

        val result = NestedBlockFilter.filter(listOf(numeric, shifted))

        assertEquals(2, result.size)
    }

    @Test
    fun `numeric-only row block merges into table with wider tolerance`() {
        // DSC_0036: нижние числовые ряды выходят за правый край таблицы на
        // 23–45 px. Армянского текста в них нет, это ячейки той же таблицы,
        // поэтому для них допуск шире — иначе числа пропадают из перевода.
        val table = OcrBlock.fromLines(
            listOf(line("Քանակ Գին Գումար", 177, 729, 1258, 3382))
        )
        val row = OcrBlock.fromLines(
            listOf(line("100 2850 2850", 758, 2603, 1303, 2688))
        )

        val result = NestedBlockFilter.filter(listOf(table, row))

        assertEquals(1, result.size)
        assertEquals(
            setOf("Քանակ Գին Գումար", "100 2850 2850"),
            result[0].lines.map { it.text }.toSet()
        )
    }

    @Test
    fun `duplicate word fragment is dropped when blocks merge`() {
        // DSC_0036: детектор выдал «ձևով» отдельным блоком внутри строки
        // «Տավարի միս թայերեն ձևով». После слияния это давало лишнюю
        // ячейку «Формально»/«In a way» в таблице.
        val container = OcrBlock.fromLines(
            listOf(line("Տավարի միս թայերեն ձևով", 100, 1800, 900, 1935))
        )
        val fragment = OcrBlock.fromLines(
            listOf(line("ձևով", 184, 1858, 316, 1929))
        )

        val result = NestedBlockFilter.filter(listOf(container, fragment))

        assertEquals(1, result.size)
        assertEquals(
            listOf("Տավարի միս թայերեն ձևով"),
            result[0].lines.map { it.text }
        )
    }

    @Test
    fun `exact duplicate line is dropped when blocks merge`() {
        val container = OcrBlock.fromLines(
            listOf(line("Թեյ", 200, 300, 313, 381))
        )
        val duplicate = OcrBlock.fromLines(
            listOf(line("Թեյ", 205, 310, 310, 380))
        )

        val result = NestedBlockFilter.filter(listOf(container, duplicate))

        assertEquals(1, result.size)
        assertEquals(listOf("Թեյ"), result[0].lines.map { it.text })
    }

    @Test
    fun `same-row fragments join a multi-line paragraph even when outside its bbox`() {
        // Aligned poster: justified first line fragments are wider/higher than the
        // paragraph union; a small «և» and a trailing word sit outside the bbox.
        val paragraph = OcrBlock.fromLines(
            listOf(
                line("զարգացման", 360, 281, 805, 327),
                line("հրավիրում է ձեզ բացահայտելու", 3, 300, 811, 352),
                line("կրթական նորարարությունն", 5, 332, 533, 385),
                line("սովորելու", 574, 408, 759, 453),
                line("փորձարկելու, թե ինչպես են", 4, 360, 842, 423),
                line("դասավանդելու փորձառությունը", 3, 420, 590, 493),
            )
        )
        val prefix = OcrBlock.fromLines(listOf(line("«Վիզուալ Հայաստան»", 0, 261, 371, 323)))
        val suffix = OcrBlock.fromLines(listOf(line("և", 813, 415, 851, 446)))

        val result = NestedBlockFilter.filter(listOf(paragraph, prefix, suffix))

        assertEquals(1, result.size)
        assertEquals(
            listOf(
                "«Վիզուալ Հայաստան»",
                "զարգացման",
                "հրավիրում է ձեզ բացահայտելու",
                "կրթական նորարարությունն",
                "փորձարկելու, թե ինչպես են",
                "սովորելու",
                "և",
                "դասավանդելու փորձառությունը",
            ),
            result[0].lines.map { it.text },
        )
    }

    @Test
    fun `row fragments of one justified line keep left-to-right order`() {
        val paragraph = OcrBlock.fromLines(
            listOf(
                line("first line", 0, 0, 900, 70),
                line("second line", 0, 88, 900, 158),
            )
        )
        val middle = OcrBlock.fromLines(listOf(line("middle", 300, 8, 500, 60)))
        val right = OcrBlock.fromLines(listOf(line("right", 600, 12, 850, 66)))

        val result = NestedBlockFilter.filter(listOf(paragraph, middle, right))

        assertEquals(1, result.size)
        assertEquals(
            listOf("first line", "middle", "right", "second line"),
            result[0].lines.map { it.text },
        )
    }

    @Test
    fun `adjacent single-line column cell stays separate from paragraph`() {
        val paragraph = OcrBlock.fromLines(
            listOf(
                line("left paragraph line one", 100, 100, 420, 136),
                line("left paragraph line two", 100, 146, 430, 182),
            )
        )
        val cell = OcrBlock.fromLines(listOf(line("right cell", 470, 104, 560, 140)))

        val result = NestedBlockFilter.filter(listOf(paragraph, cell))

        assertEquals(2, result.size)
        assertEquals(setOf("left paragraph line one", "left paragraph line two"),
            result.first { it.lines.size == 2 }.lines.map { it.text }.toSet())
        assertEquals(listOf("right cell"), result.first { it.lines.size == 1 }.lines.map { it.text })
    }

    @Test
    fun `chain of justified fragments right of paragraph joins both`() {
        val paragraph = OcrBlock.fromLines(
            listOf(
                line("Ծանոթանալ", 109, 686, 342, 748),
                line("տեխնոլոգիային", 116, 730, 412, 790),
            )
        )
        val first = OcrBlock.fromLines(listOf(line("Բրեյնոգրաֆ", 425, 698, 681, 756)))
        val second = OcrBlock.fromLines(listOf(line("հայկական", 773, 707, 980, 764)))

        val result = NestedBlockFilter.filter(listOf(paragraph, first, second))

        assertEquals(1, result.size)
        assertEquals(4, result[0].lines.size)
        assertEquals(
            setOf("Ծանոթանալ", "տեխնոլոգիային", "Բրեյնոգրաֆ", "հայկական"),
            result[0].lines.map { it.text }.toSet(),
        )
    }

    @Test
    fun `duplicate word inside single block is dropped`() {
        // Тот же дубль «ձևով», но сегментатор уже положил обрезок в один
        // блок с полной строкой — слияния блоков не происходит, дедуп
        // должен работать на уровне любого блока.
        val block = OcrBlock.fromLines(
            listOf(
                line("Տավարի միս թայերեն ձևով", 100, 1800, 900, 1935),
                line("ձևով", 184, 1858, 316, 1929)
            )
        )

        val result = NestedBlockFilter.filter(listOf(block))

        assertEquals(1, result.size)
        assertEquals(
            listOf("Տավարի միս թայերեն ձևով"),
            result[0].lines.map { it.text }
        )
    }

    @Test
    fun `chain containment merges into outermost block`() {
        val outer = OcrBlock.fromLines(listOf(line("արտաքին", 0, 0, 1000, 1000)))
        val middle = OcrBlock.fromLines(listOf(line("միջին", 100, 100, 900, 900)))
        val inner = OcrBlock.fromLines(listOf(line("ներս", 400, 400, 600, 600)))

        val result = NestedBlockFilter.filter(listOf(outer, middle, inner))

        assertEquals(1, result.size)
        assertEquals(
            setOf("արտաքին", "միջին", "ներս"),
            result[0].lines.map { it.text }.toSet()
        )
    }

    @Test
    fun `equal rects merge later into earlier`() {
        val first = OcrBlock.fromLines(listOf(line("առաջին", 100, 100, 400, 140)))
        val second = OcrBlock.fromLines(listOf(line("երկրորդ", 100, 100, 400, 140)))

        val result = NestedBlockFilter.filter(listOf(first, second))

        assertEquals(1, result.size)
        assertEquals(listOf("առաջին", "երկրորդ"), result[0].lines.map { it.text })
    }
}
