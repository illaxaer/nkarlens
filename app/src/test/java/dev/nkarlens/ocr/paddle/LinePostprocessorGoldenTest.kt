package dev.nkarlens.ocr.paddle

import dev.nkarlens.ocr.BoundingBox
import dev.nkarlens.ocr.OcrLine
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import java.io.File

/**
 * Golden check of the line postprocessor against the 25-photo desktop corpus.
 *
 * The TSV rows are in the e2e input coordinate space (long side 4096), not the
 * original EXIF photo size; sizes are hardcoded per photo because the corpus is
 * fixed and ImageIO cannot read the EXIF orientation here (Task 1 measurement).
 * The corpus lives outside the repo, so the test skips when it is absent.
 */
class LinePostprocessorGoldenTest {

    private data class Photo(val stem: String, val width: Int, val height: Int)

    private val corpus = File("/mnt/temp/opencode/ocr-debug/results/e2e-matched-2000")

    private val photos = listOf(
        Photo("DSC_0001", 2310, 4096),
        Photo("DSC_0002", 2310, 4096),
        Photo("DSC_0003", 2310, 4096),
        Photo("DSC_0004", 4096, 2310),
        Photo("DSC_0005", 2310, 4096),
        Photo("DSC_0006", 2310, 4096),
        Photo("DSC_0007", 4096, 2310),
        Photo("DSC_0008", 4096, 2310),
        Photo("DSC_0009", 2310, 4096),
        Photo("DSC_0010", 2310, 4096),
        Photo("DSC_0011", 2310, 4096),
        Photo("DSC_0012", 2310, 4096),
        Photo("DSC_0013", 2310, 4096),
        Photo("DSC_0014", 2310, 4096),
        Photo("DSC_0015", 2310, 4096),
        Photo("DSC_0016", 2310, 4096),
        Photo("DSC_0017", 2310, 4096),
        Photo("DSC_0018", 2310, 4096),
        Photo("DSC_0019", 2310, 4096),
        Photo("DSC_0020", 2310, 4096),
        Photo("DSC_0021", 2310, 4096),
        Photo("DSC_0022", 2310, 4096),
        Photo("DSC_0023", 4096, 2310),
        Photo("DSC_0024", 2310, 4096),
        Photo("DSC_0025", 2310, 4096),
    )

    /** Eyeball-classified garbage from the Task 1 measurement (18 lines on 8 photos). */
    private val knownGarbage = mapOf(
        "DSC_0001" to listOf("вот8тз52"),
        "DSC_0006" to listOf("ооэвбэ9zв983"),
        "DSC_0007" to listOf("ՀԱՀ05S47Տ"),
        "DSC_0010" to listOf("1 է", "ооое1112"),
        "DSC_0014" to listOf(
            "4 YАОF384 7КАИXՏZxN",
            "1 է",
            "1 ճ",
            "1N",
            "эоэz14в9",
            "оввв0633",
        ),
        "DSC_0015" to listOf("Է G2ZKMFВC ՕSYFВ7SРИA", "3 է", "овввв762"),
        "DSC_0019" to listOf("овов0403"),
        "DSC_0025" to listOf("4 YHОРF38N M9NOVE775Բ", "5 Ճ"),
    )

    /** Postprocessed texts that must be present. */
    private val keyFields = mapOf(
        "DSC_0002" to listOf(
            "Հ43Հ 00471352",
        ),
        "DSC_0003" to listOf(
            "Հ3Հ 00-71352",
        ),
        "DSC_0004" to listOf(
            "Անկանխիկ",
            "Շնորհակալություն",
            "Ֆիսկալ",
            "600",
            "500",
            "460",
            "570",
            "290",
        ),
        "DSC_0014" to listOf(
            "Սուրճ Լատե",
            "(Տաք)",
            "800",
            "1,350",
            "2,400",
            "250",
            "08.11. 2026 14:49",
            "Ֆիսկալ",
            "03547155",
        ),
        "DSC_0025" to listOf(
            "21:09",
            "03547155",
            "794В1642",
            "51697687",
            "001151",
            "Ամսաթիվ",
            "Պատվեր N 052",
        ),
    )

    private val receiptKey = Regex("Ընդհանուր|Ամսաթիվ|Ֆիսկալ|Պատվեր|Total|Շնորհակալություն")

    @Before
    fun requireCorpus() {
        assumeTrue(
            "golden corpus is not present under $corpus",
            corpus.isDirectory && File(corpus, "DSC_0014.tsv").isFile,
        )
    }

    @Test
    fun knownGarbageIsRemoved() {
        for (photo in photos) {
            val texts = process(photo).map { it.text }
            for (garbage in knownGarbage[photo.stem].orEmpty()) {
                assertFalse(
                    "${photo.stem}: known garbage survived «$garbage»",
                    texts.contains(garbage),
                )
            }
        }
    }

    @Test
    fun keyFieldsSurvive() {
        for (photo in photos) {
            val texts = process(photo).map { it.text }
            for (key in keyFields[photo.stem].orEmpty()) {
                assertTrue(
                    "${photo.stem}: key field missing «$key» in $texts",
                    texts.any { it.contains(key) },
                )
            }
        }
    }

    @Test
    fun removedLinesMatchIndependentSignature() {
        for (photo in photos) {
            val input = read(photo)
            val output = LinePostprocessor.postprocess(input, photo.width, photo.height)
            val remaining = output.groupingBy { it.bbox }.eachCount().toMutableMap()
            for (line in input) {
                val count = remaining[line.bbox] ?: 0
                if (count > 0) {
                    remaining[line.bbox] = count - 1
                    continue
                }
                assertTrue(
                    "${photo.stem}: removed «${line.text}» matches no independent garbage signature",
                    looksGarbage(line.text),
                )
            }
        }
    }

    @Test
    fun serialsAndReceiptKeysSurvive() {
        for (photo in photos) {
            val input = read(photo)
            val output = LinePostprocessor.postprocess(input, photo.width, photo.height)
            val outputBoxes = output.map { it.bbox }.toSet()
            for (line in input) {
                val hasSerial = line.text.split(Regex("\\s+"))
                    .any { token -> token.count { it.isDigit() } >= 5 }
                if (!hasSerial && !receiptKey.containsMatchIn(line.text)) continue
                assertTrue(
                    "${photo.stem}: protected line dropped «${line.text}»",
                    line.bbox in outputBoxes,
                )
            }
        }
    }

    private fun process(photo: Photo): List<OcrLine> =
        LinePostprocessor.postprocess(read(photo), photo.width, photo.height)

    private fun read(photo: Photo): List<OcrLine> =
        File(corpus, "${photo.stem}.tsv").readLines()
            .filter { it.isNotBlank() }
            .map { row ->
                val f = row.split("\t")
                OcrLine(
                    text = f[4],
                    confidence = f[5].toInt(),
                    bbox = BoundingBox(f[0].toInt(), f[1].toInt(), f[2].toInt(), f[3].toInt()),
                )
            }

    /** Independent restatement of the spec's text signatures (not imported from production). */
    private fun looksGarbage(text: String): Boolean {
        val scripts = text.mapNotNull(::scriptOf).toSet()
        if (scripts.size >= 3) return true
        if (text.split(Regex("\\s+")).any { token ->
                token.any { it.isLetter() } && token.any { it.isDigit() }
            }
        ) return true
        val trimmed = text.trim()
        return trimmed.count { !it.isWhitespace() } <= 3 &&
            Regex("\\d{1,2}\\s?\\p{L}").matchEntire(trimmed) != null
    }

    private fun scriptOf(ch: Char): Char? = when (ch.code) {
        in 0x0530..0x058F -> 'A'
        in 0x0370..0x03FF -> 'G'
        in 0x0400..0x04FF -> 'C'
        else -> if (ch in 'A'..'Z' || ch in 'a'..'z') 'L' else null
    }
}
