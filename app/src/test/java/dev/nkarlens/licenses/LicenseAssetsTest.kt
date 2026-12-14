package dev.nkarlens.licenses

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Verifies that the license texts and notices shipped in the APK are present and
 * describe the models the app actually uses.
 */
class LicenseAssetsTest {

    private val licensesDir: File by lazy {
        listOf(
            File("src/main/assets/licenses"),
            File("app/src/main/assets/licenses"),
        ).firstOrNull { it.isDirectory }
            ?: error("licenses asset directory not found")
    }

    private fun read(name: String): String =
        File(licensesDir, name).readText(Charsets.UTF_8)

    @Test
    fun `all license and notice assets are present`() {
        val required = listOf(
            "THIRD_PARTY_NOTICES.md",
            "NOTICE.txt",
            "LICENSE-APACHE-2.0.txt",
            "LICENSE-MIT.txt",
            "LICENSE-CC-BY-NC-4.0.txt",
            "LICENSE-CC-BY-SA-4.0.txt",
            "LICENSE-LLVM-EXCEPTION.txt",
        )
        for (name in required) {
            val file = File(licensesDir, name)
            assertTrue("missing $name", file.isFile)
            assertTrue("empty $name", file.length() > 0)
        }
    }

    @Test
    fun `notice names the shipped models`() {
        val notice = read("NOTICE.txt")
        assertTrue(notice.contains("PP-OCRv5"))
        assertTrue(notice.contains("Calfa"))
        assertTrue(notice.contains("NLLB-200"))
        assertTrue(notice.contains("Tatoeba"))
        assertTrue(notice.contains("CC BY-NC 4.0"))
        assertTrue(notice.contains("Apache License 2.0"))
    }

    @Test
    fun `third-party notices describe NLLB instead of OPUS-MT as the RU model`() {
        val notices = read("THIRD_PARTY_NOTICES.md")
        assertTrue(notices.contains("NLLB-200 distilled 600M"))
        assertTrue(notices.contains("Tatoeba-Challenge"))
        assertTrue(notices.contains("CC BY-NC 4.0"))
        assertFalse(notices.contains("OPUS-MT `hy-ru`"))
    }

    @Test
    fun `full license texts are real`() {
        assertTrue(read("LICENSE-APACHE-2.0.txt").contains("Apache License"))
        assertTrue(read("LICENSE-APACHE-2.0.txt").contains("Version 2.0"))
        assertTrue(read("LICENSE-MIT.txt").contains("Permission is hereby granted"))
        assertTrue(read("LICENSE-CC-BY-NC-4.0.txt").contains("Attribution-NonCommercial 4.0 International"))
        assertTrue(read("LICENSE-CC-BY-SA-4.0.txt").contains("Attribution-ShareAlike 4.0 International"))
        assertTrue(read("LICENSE-LLVM-EXCEPTION.txt").contains("LLVM Exceptions"))
    }
}
