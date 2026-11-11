package dev.nkarlens.ocr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BlockSegmenterTest {

    private fun line(
        text: String,
        left: Int,
        top: Int,
        width: Int = 300,
        height: Int = 40,
        confidence: Int = 90,
    ): OcrLine = OcrLine(
        text = text,
        confidence = confidence,
        bbox = BoundingBox.of(left, top, width, height),
    )

    @Test
    fun emptyInputProducesNoBlocks() {
        assertTrue(BlockSegmenter.segment(emptyList()).isEmpty())
    }

    @Test
    fun singleLineBecomesLineBlock() {
        val blocks = BlockSegmenter.segment(listOf(line("one", 0, 0)))

        assertEquals(1, blocks.size)
        assertEquals(BlockType.LINE, blocks.single().type)
        assertEquals("one", blocks.single().text)
    }

    @Test
    fun closeLinesFormParagraph() {
        val blocks = BlockSegmenter.segment(
            listOf(
                line("first", 0, 0),
                line("second", 0, 50),
            )
        )

        assertEquals(1, blocks.size)
        assertEquals(BlockType.PARAGRAPH, blocks.single().type)
        assertEquals(2, blocks.single().lines.size)
        assertEquals("first\nsecond", blocks.single().text)
    }

    @Test
    fun farApartLinesStaySeparate() {
        val blocks = BlockSegmenter.segment(
            listOf(
                line("top", 0, 0),
                line("bottom", 0, 300),
            )
        )

        assertEquals(2, blocks.size)
    }

    @Test
    fun headingIsSeparatedByHeightRatio() {
        val blocks = BlockSegmenter.segment(
            listOf(
                line("HEADING", 0, 0, height = 80),
                line("body", 0, 90, height = 30),
            )
        )

        assertEquals(2, blocks.size)
    }

    @Test
    fun twoColumnsStaySeparate() {
        val blocks = BlockSegmenter.segment(
            listOf(
                line("left 1", 0, 0, width = 300),
                line("left 2", 0, 60, width = 300),
                line("right 1", 500, 0, width = 300),
                line("right 2", 500, 60, width = 300),
            )
        )

        assertEquals(2, blocks.size)
        assertEquals(2, blocks[0].lines.size)
        assertEquals(2, blocks[1].lines.size)
    }

    @Test
    fun indentedLineConnectsByCenterDistance() {
        val blocks = BlockSegmenter.segment(
            listOf(
                line("first", 0, 0, width = 100, height = 50),
                line("indented", 80, 40, width = 100, height = 50),
            )
        )

        assertEquals(1, blocks.size)
    }

    @Test
    fun overlappingLinesConnect() {
        val blocks = BlockSegmenter.segment(
            listOf(
                line("first", 0, 0),
                line("second", 0, 20),
            )
        )

        assertEquals(1, blocks.size)
    }

    @Test
    fun linesInsideBlockAreSortedTopToBottom() {
        val blocks = BlockSegmenter.segment(
            listOf(
                line("second", 0, 50),
                line("first", 0, 0),
            )
        )

        assertEquals("first", blocks.single().lines[0].text)
        assertEquals("second", blocks.single().lines[1].text)
    }

    @Test
    fun blocksAreSortedTopToBottom() {
        val blocks = BlockSegmenter.segment(
            listOf(
                line("bottom", 0, 300),
                line("top", 0, 0),
            )
        )

        assertEquals("top", blocks[0].text)
        assertEquals("bottom", blocks[1].text)
    }

    @Test
    fun blockConfidenceIsAverageOfLineConfidence() {
        val blocks = BlockSegmenter.segment(
            listOf(
                line("first", 0, 0, confidence = 80),
                line("second", 0, 50, confidence = 40),
            )
        )

        assertEquals(60, blocks.single().confidence)
    }
}
