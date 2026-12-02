package dev.nkarlens.spell

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Device-side consistency check: loads the real packaged assets through
 * [AssetWordOracle] and runs the same golden fixture as the JVM tests.
 */
@RunWith(AndroidJUnit4::class)
class SpellAssetsDeviceTest {

    @Test
    fun realAssetsMatchGoldenAndProtectedWords() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val oracle = AssetWordOracle.fromAssets(context)
        val normalizer = SafeNormalizer(oracle, oracle.excluded, protected = oracle)

        val golden = listOf(
            "մպելիք Արմար թարխուն 1" to "ըմպելիք Արմար թարխուն 1",
            "(19C5) Հաց լավոնական կտր" to "(19C5) Հաց սլավոնական կտր",
            "(2403) ճխախոտ НHes Armber" to "(2403) ծխախոտ НHes Armber",
            "(2403) ճխախոտ Hehs Amber" to "(2403) ծխախոտ Hehs Amber",
            "(222) Թույլ զազավորված ը" to "(222) Թույլ գազավորված ը",
            "(2202) Թույլ զազավորված ը" to "(2202) Թույլ գազավորված ը",
            "մպելիք Արմար թարխուն 11" to "ըմպելիք Արմար թարխուն 11",
            "ումար" to "գումար",
            "Շնորհակլությւն, որ նտրել եք մե:" to "Շնորհակլությւն, որ ընտրել եք մե:",
            "է լանում" to "է կլանում",
            "Մև լանում" to "Մև կլանում",
            "ՀԴՄ կորոնի ումար" to "ՀԴՄ կորոնի գումար",
        )
        for ((input, expected) in golden) {
            assertEquals(input, expected, normalizer.normalize(input).text)
        }

        // `օրինա` is a rare but valid Tetrak form (freq 3). The exact
        // dictionary must leave it alone; the old Bloom false negative
        // corrected it to `օրինակ` by accident.
        assertEquals("օրինա", normalizer.normalize("օրինա").text)

        // `շանի` is also a rare valid Tetrak form (freq 23); the exact
        // dictionary does not treat it as a clipped `նշանի`.
        assertEquals("շանի", normalizer.normalize("շանի").text)

        // Valid inflections are either in the exact list or protected.
        for (word in listOf("ագռավներ", "ադամ", "խտին", "ագրիկոլ", "աբովյան")) {
            assertTrue("known: $word", oracle.contains(word) || oracle.isValid(word))
            assertEquals(word, word, normalizer.normalize(word).text)
        }

        // A valid common word is never touched.
        assertTrue(oracle.isValid("ըմպելիք"))
        assertEquals("ըմպելիք", "ըմպելիք", normalizer.normalize("ըմպելիք").text)
    }

    @Test
    fun normalizerSpeedOnDevice() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val loadStart = System.nanoTime()
        val oracle = AssetWordOracle.fromAssets(context)
        val loadMs = (System.nanoTime() - loadStart) / 1e6
        val normalizer = SafeNormalizer(oracle, oracle.excluded, protected = oracle)

        val sampleLines = listOf(
            "մպելիք Արմար թարխուն 1",
            "(2403) ճխախոտ НHes Armber",
            "(222) Թույլ զազավորված ը",
            "ումար",
            "Հկիչ շանի լսնակ՝ 2",
            "ըմպելիք",
            "ագրիկոլ",
        )
        val sample = (0 until 10).flatMap { sampleLines }.joinToString("\n")
        repeat(5) { normalizer.normalize(sample) }

        val runs = 20
        val start = System.nanoTime()
        repeat(runs) { normalizer.normalize(sample) }
        val perPhotoMs = (System.nanoTime() - start) / 1e6 / runs
        val words = sample.split(Regex("\\s+")).size
        Log.i(
            "SPELL_PERF",
            "load=${"%.1f".format(loadMs)}ms lines=70 words=$words perPhoto=${"%.2f".format(perPhotoMs)}ms",
        )
        assertTrue("normalizer too slow: $perPhotoMs ms", perPhotoMs < 1000.0)
    }
}
