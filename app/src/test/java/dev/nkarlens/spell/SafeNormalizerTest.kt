package dev.nkarlens.spell

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SafeNormalizerTest {

    private class FakeOracle(
        private val oov: Set<String>,
        private val frequencies: Map<String, Int>,
    ) : WordOracle {
        override fun isValid(word: String): Boolean = word.lowercase() !in oov
        override fun frequency(word: String): Int = frequencies[word.lowercase()] ?: 0
    }

    private val frequencies = mapOf(
        "ըմպելիք" to 26,
        "ծխախոտ" to 92,
        "գազավորված" to 2,
        "սլավոնական" to 28,
        "օրինակ" to 2140,
        "ընտրել" to 100,
        "կլանում" to 54,
        "նշանի" to 42,
        "գումար" to 84,
        "գրական" to 1070,
        "հարմար" to 1000,
        "շնորհակալություն" to 67,
        "անձրև" to 43,
        "ապրանք" to 81,
    )

    private val oov = setOf(
        "մպելիք",
        "զազավորված",
        "ճխախոտ",
        "լավոնական",
        "օրինա",
        "նտրել",
        "լանում",
        "շանի",
        "ումար",
        "րական",
        "արակիր",
        "հդմ",
        "աահ",
        "արմար",
        "դասիչ",
        "պահպանեք",
        "abc",
        "n51688309",
        "2",
        "շնորհակալությոն",
        "անձր",
        "ապրանքք",
    )

    private val golden = listOf(
        "մպելիք Արմար թարխուն 1" to "ըմպելիք Արմար թարխուն 1",
        "(19C5) Հաց լավոնական կտր" to "(19C5) Հաց սլավոնական կտր",
        "(2403) ճխախոտ НHes Armber" to "(2403) ծխախոտ НHes Armber",
        "մպելիք Արմար թարխուն 1" to "ըմպելիք Արմար թարխուն 1",
        "(2403) ճխախոտ Hehs Amber" to "(2403) ծխախոտ Hehs Amber",
        "(222) Թույլ զազավորված ը" to "(222) Թույլ գազավորված ը",
        "մպելիք Արմար թարխուն 1" to "ըմպելիք Արմար թարխուն 1",
        "(2202) Թույլ զազավորված ը" to "(2202) Թույլ գազավորված ը",
        "մպելիք Արմար թարխուն 11" to "ըմպելիք Արմար թարխուն 11",
        // Fake oracle marks օրինա OOV to exercise edge insertion; the real
        // Tetrak list contains it as a rare valid form, so the device
        // fixture deliberately asserts that it stays unchanged.
        "CTient сорy /Հաճախորդի օրինա" to "CTient сорy /Հաճախորդի օրինակ",
        "ումար" to "գումար",
        "Շնորհակլությւն, որ նտրել եք մե:" to "Շնորհակլությւն, որ ընտրել եք մե:",
        "է լանում" to "է կլանում",
        // Same as օրինա: the fake oracle marks շանի OOV here, while the
        // real Tetrak list has it as a rare valid form; the device test
        // asserts it stays unchanged.
        "Հկիչ շանի լսնակ՝ 2" to "Հկիչ նշանի լսնակ՝ 2",
        "ումար" to "գումար",
        "Մև լանում" to "Մև կլանում",
        "ումար" to "գումար",
        "ՀԴՄ կորոնի ումար" to "ՀԴՄ կորոնի գումար",
    )

    @Test
    fun `golden fixture corrects exactly the confirmed rows`() {
        val normalizer = SafeNormalizer(FakeOracle(oov, frequencies))
        for ((original, expected) in golden) {
            val result = normalizer.normalize(original)
            assertEquals("input: $original", expected, result.text)
            assertEquals("corrections for: $original", 1, result.corrections.size)
            assertTrue("corrected token for: $original", result.corrections[0].corrected.isNotEmpty())
        }
    }

    @Test
    fun `all caps tokens are never corrected`() {
        val normalizer = SafeNormalizer(FakeOracle(oov, frequencies))
        for (token in listOf("ԱՐԱԿԻՐ", "ՀԴՄ", "ԱԱՀ", "ՄՊԵԼԻՔ")) {
            val result = normalizer.normalize(token)
            assertEquals(token, result.text)
            assertTrue("no corrections for $token", result.corrections.isEmpty())
        }
    }

    @Test
    fun `title case tokens are never corrected`() {
        val normalizer = SafeNormalizer(FakeOracle(oov, frequencies))
        for (token in listOf("Արմար", "Դասիչ", "Պահպանեք")) {
            val result = normalizer.normalize(token)
            assertEquals(token, result.text)
            assertTrue("no corrections for $token", result.corrections.isEmpty())
        }
    }

    @Test
    fun `latin and digit tokens are untouched`() {
        val normalizer = SafeNormalizer(FakeOracle(oov, frequencies))
        for (token in listOf("abc", "N51688309", "2%")) {
            val result = normalizer.normalize(token)
            assertEquals(token, result.text)
            assertTrue("no corrections for $token", result.corrections.isEmpty())
        }
    }

    @Test
    fun `line fragment is not corrected`() {
        val normalizer = SafeNormalizer(FakeOracle(oov, frequencies))
        val result = normalizer.normalize("բաժնետի\nրական")
        assertEquals("բաժնետի\nրական", result.text)
        assertTrue(result.corrections.isEmpty())
    }

    @Test
    fun `excluded candidate is not applied`() {
        val normalizer = SafeNormalizer(FakeOracle(oov, frequencies), exclude = setOf("սլավոնական"))
        val result = normalizer.normalize("լավոնական")
        assertEquals("լավոնական", result.text)
        assertTrue(result.corrections.isEmpty())
    }

    @Test
    fun `service word typo is corrected`() {
        val normalizer = SafeNormalizer(FakeOracle(oov, frequencies))
        val result = normalizer.normalize("շնորհակալությոն")
        assertEquals("շնորհակալություն", result.text)
        assertEquals(
            listOf(Correction("շնորհակալությոն", "շնորհակալություն", Category.SERVICE)),
            result.corrections,
        )
    }

    @Test
    fun `edge insertion repairs a dropped final ligature`() {
        val normalizer = SafeNormalizer(FakeOracle(oov, frequencies))
        val result = normalizer.normalize("անձր")
        assertEquals("անձրև", result.text)
        assertEquals(
            listOf(Correction("անձր", "անձրև", Category.EDGE)),
            result.corrections,
        )
    }

    @Test
    fun `service whitelist covers receipt terms`() {
        val normalizer = SafeNormalizer(FakeOracle(oov, frequencies))
        val result = normalizer.normalize("ապրանքք")
        assertEquals("ապրանք", result.text)
        assertEquals(
            listOf(Correction("ապրանքք", "ապրանք", Category.SERVICE)),
            result.corrections,
        )
    }

    private class FakeProtected(private val words: Set<String>) : ProtectedWords {
        override fun contains(word: String): Boolean = word.lowercase() in words
    }

    @Test
    fun `protected valid inflections are not corrected`() {
        val oracle = FakeOracle(
            oov = setOf("ագռավներ", "ադամ", "խտին", "բրենդ"),
            frequencies = mapOf("ագռավների" to 5, "ադամն" to 4, "ախտին" to 2, "բրենդ" to 3),
        )
        val normalizer = SafeNormalizer(
            oracle,
            protected = FakeProtected(setOf("ագռավներ", "ադամ", "խտին", "բրենդ")),
        )
        for (word in listOf("ագռավներ", "ադամ", "խտին", "բրենդ")) {
            val result = normalizer.normalize(word)
            assertEquals(word, result.text)
            assertTrue("no corrections for $word", result.corrections.isEmpty())
        }
    }

    @Test
    fun `without protection a valid inflection would be corrected`() {
        val oracle = FakeOracle(
            oov = setOf("ագռավներ"),
            frequencies = mapOf("ագռավների" to 5),
        )
        val normalizer = SafeNormalizer(oracle)
        assertEquals("ագռավների", normalizer.normalize("ագռավներ").text)
    }
}
