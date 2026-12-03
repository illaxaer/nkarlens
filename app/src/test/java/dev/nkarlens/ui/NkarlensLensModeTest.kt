package dev.nkarlens.ui

import dev.nkarlens.domain.BlockStrategy
import dev.nkarlens.domain.LensOverlayItem
import dev.nkarlens.domain.LensState
import dev.nkarlens.domain.Language
import dev.nkarlens.domain.TranslatedBlock
import dev.nkarlens.domain.UiState
import dev.nkarlens.lens.LensTapController
import dev.nkarlens.lens.TapOutcome
import dev.nkarlens.ocr.BoundingBox
import dev.nkarlens.spell.SafeNormalizer
import dev.nkarlens.spell.WordOracle
import dev.nkarlens.translate.BlockTranslator
import dev.nkarlens.translate.Translator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.jvm.Volatile

/**
 * Pins the ViewModel `setLensMode` contract through its JVM-testable pieces
 * (same seam as JobCoordinator in NkarlensViewModelConcurrencyTest — the
 * ViewModel itself needs an Application, so it stays off the JVM):
 * - [LensMode.apply] is the state transform setLensMode applies to UiState;
 * - [JobCoordinator.launchLens]/[cancelLens] is the in-flight lens-work hook
 *   setLensMode(false) cancels through;
 * - [LensLanguageRefresh.relaunchInNewLanguage] is the lens branch of the
 *   ViewModel setLanguage: cancel old taps, begin a new writer generation,
 *   reset translated plaques and relaunch exactly them.
 */
class NkarlensLensModeTest {

    private fun listState() = UiState(
        image = null,
        blocks = listOf(
            TranslatedBlock(
                id = 0,
                originalText = "Բարև",
                translation = "Привет",
                confidence = 90,
                bbox = BoundingBox(0, 0, 10, 10),
                strategy = BlockStrategy.NMT_ONLY,
            ),
        ),
        error = "старая ошибка",
    )

    @Test
    fun activatingLensSetsLensActiveAndClearsError() {
        val state = listState()
        assertFalse("list mode must start with lensActive = false", state.lensActive)

        val activated = LensMode.apply(state, active = true)

        assertTrue("setLensMode(true) must set lensActive", activated.lensActive)
        assertNull("setLensMode(true) must clear error", activated.error)
    }

    @Test
    fun deactivatingLensClearsLensActiveAndError() {
        val activated = LensMode.apply(listState(), active = true)

        val deactivated = LensMode.apply(activated, active = false)

        assertFalse("setLensMode(false) must clear lensActive", deactivated.lensActive)
        assertNull("setLensMode(false) must clear error", deactivated.error)
    }

    @Test
    fun togglingDoesNotTouchListState() {
        val state = listState()
        val block = state.blocks.single()

        val activated = LensMode.apply(state, active = true)
        val deactivated = LensMode.apply(activated, active = false)

        assertSame("toggling must not touch image of the list state", state.image, deactivated.image)
        assertSame("toggling must not touch blocks of the list state", state.blocks, deactivated.blocks)
        assertSame("toggling must not mutate the block itself", block, deactivated.blocks.single())
        assertTrue("list state must survive the round trip", deactivated.blocks.single().translation == "Привет")
    }

    @Test
    fun deactivateCancelsInFlightLensWork() = runBlocking {
        val scope = CoroutineScope(Dispatchers.Default + Job())
        val coordinator = JobCoordinator(scope)
        val started = CountDownLatch(1)
        val lensJob = coordinator.launchLens {
            started.countDown()
            delay(60_000)
        }
        assertTrue("lens body never started", started.await(5, TimeUnit.SECONDS))
        assertTrue(lensJob.isActive)

        // setLensMode(false) runs this through the ViewModel.
        coordinator.cancelLens()
        lensJob.join()
        assertTrue("deactivating must cancel in-flight lens work", lensJob.isCancelled)
        assertFalse(coordinator.isAnalyzing)

        scope.cancel()
    }

    @Test
    fun relaunchingLensReplacesPreviousWork() = runBlocking {
        val scope = CoroutineScope(Dispatchers.Default + Job())
        val coordinator = JobCoordinator(scope)
        val first = coordinator.launchLens { delay(60_000) }
        val second = coordinator.launchLens { delay(60_000) }

        first.join()
        assertTrue("a new lens launch must cancel the previous one", first.isCancelled)
        assertTrue(second.isActive)
        assertNotSame("the coordinator must track the latest lens job", first, second)

        coordinator.cancelLens()
        second.join()
        scope.cancel()
    }

    // --- Task 8: tap-to-translate orchestration ----------------------------------

    private val tapItem = LensOverlayItem(
        id = 7,
        bbox = BoundingBox(1, 2, 3, 4),
        words = emptyList(),
        originalText = "Բարև",
        translatedText = "Բարև",
        strategy = BlockStrategy.NMT_ONLY,
        isProperNoun = false,
    )

    private class FakeTranslator(
        val onCall: () -> String,
    ) : Translator {
        override val name = "fake"
        override fun preload(source: String, target: String) = true
        override fun translate(text: String, source: String, target: String): String = onCall()
        override fun translateLines(lines: List<String>, source: String, target: String) =
            lines.map { onCall() }
        override fun close() = Unit
    }

    private class RecordingAccessor(
        initial: LensState,
        @Volatile var translator: BlockTranslator?,
        /** Called on every ensureTranslator(); default is no-op. */
        var ensureAction: suspend () -> Unit = {},
        /** Whether the accessor claims a healthy translator for the requested target. */
        var translationAvailable: Boolean = true,
    ) : LensTapController.StateAccessor {
        @Volatile var currentState: LensState = initial
        @Volatile var ensureCount: Int = 0
        /** Records every carryTranslation() call as (normalizedText, translated). */
        val carryCalls: MutableList<Pair<String, TranslatedBlock>> = mutableListOf()
        private var generation = 0L
        override fun current() = currentState
        override fun currentToken() = generation
        override fun update(token: Long, transform: (LensState) -> LensState): Boolean =
            synchronized(this) {
                if (token != generation) {
                    false
                } else {
                    currentState = transform(currentState)
                    true
                }
            }
        override fun getBlockTranslator() = translator
        override fun isTranslationAvailable(target: Language) = translationAvailable
        override suspend fun ensureTranslator() {
            ensureCount++
            ensureAction()
        }
        override fun carryTranslation(normalizedText: String, translated: TranslatedBlock) {
            carryCalls.add(normalizedText to translated)
        }
    }

    private fun CoroutineScope.translateAsync(
        controller: LensTapController,
        accessor: RecordingAccessor,
        item: LensOverlayItem,
        target: Language = Language.RU,
    ): Job {
        val token = accessor.currentToken()
        return launch(Dispatchers.Default) {
            controller.translate(item, target, token)
        }
    }

    @Test
    fun translateLensBlockSynchronouslyMarksBusy() {
        val scope = CoroutineScope(Dispatchers.Default + Job())
        val accessor = RecordingAccessor(
            initial = LensState(items = listOf(tapItem)),
            translator = null,
        )
        val controller = LensTapController(accessor, Mutex())

        controller.markBusy(tapItem)

        assertTrue(
            "the busy indicator must flip synchronously on the caller thread (id missing)",
            accessor.currentState.translatingIds.contains(tapItem.id),
        )
        scope.cancel()
    }

    @Test
    fun translateLensBlockAsyncClearsIdWhenTranslatorMissing() = runBlocking {
        val scope = CoroutineScope(Dispatchers.Default + Job())
        val accessor = RecordingAccessor(
            initial = LensState(items = listOf(tapItem), translatingIds = setOf(tapItem.id)),
            translator = null,
        )
        val controller = LensTapController(accessor, Mutex())

        val job = translateAsync(controller, accessor, tapItem)
        job.join()

        assertFalse(
            "without a translator, the id must be cleared from translatingIds",
            accessor.currentState.translatingIds.contains(tapItem.id),
        )
        scope.cancel()
    }

    @Test
    fun missingTranslatorReturnsMissingOutcome() = runBlocking {
        val accessor = RecordingAccessor(
            initial = LensState(items = listOf(tapItem), translatingIds = setOf(tapItem.id)),
            translator = null,
        )
        accessor.translationAvailable = false
        val controller = LensTapController(accessor, Mutex())

        val outcome = controller.translate(tapItem, Language.RU, accessor.currentToken())

        assertEquals(TapOutcome.MISSING_TRANSLATOR, outcome)
        assertFalse(accessor.currentState.translatingIds.contains(tapItem.id))
    }

    @Test
    fun successfulTapReturnsApplied() = runBlocking {
        val accessor = RecordingAccessor(
            initial = LensState(items = listOf(tapItem), translatingIds = setOf(tapItem.id)),
            translator = BlockTranslator(translator = FakeTranslator { "Привет" }),
        )
        val controller = LensTapController(accessor, Mutex())

        val outcome = controller.translate(tapItem, Language.RU, accessor.currentToken())

        assertEquals(TapOutcome.APPLIED, outcome)
    }

    @Test
    fun translateLensBlockSubstitutesTranslationOnCompletion() = runBlocking {
        val scope = CoroutineScope(Dispatchers.Default + Job())
        val fake = FakeTranslator { "Привет" }
        val accessor = RecordingAccessor(
            initial = LensState(items = listOf(tapItem), translatingIds = setOf(tapItem.id)),
            translator = BlockTranslator(translator = fake),
        )
        val controller = LensTapController(accessor, Mutex())

        val job = translateAsync(controller, accessor, tapItem)
        job.join()

        assertEquals("Привет", accessor.currentState.items.single().translatedText)
        assertFalse(
            "completed translations must be removed from translatingIds",
            accessor.currentState.translatingIds.contains(tapItem.id),
        )
        scope.cancel()
    }

    @Test
    fun translatingIdsVisibleWhileTranslationInFlight() = runBlocking {
        val scope = CoroutineScope(Dispatchers.Default + Job())
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        val fake = FakeTranslator {
            started.countDown()
            release.await(5, TimeUnit.SECONDS)
            "Привет"
        }
        val accessor = RecordingAccessor(
            initial = LensState(items = listOf(tapItem)),
            translator = BlockTranslator(translator = fake),
        )
        val controller = LensTapController(accessor, Mutex())

        // markBusy is the synchronous <100ms contract.
        controller.markBusy(tapItem)
        assertTrue(accessor.currentState.translatingIds.contains(tapItem.id))

        val job = translateAsync(controller, accessor, tapItem)
        assertTrue(
            "translator body never started",
            started.await(5, TimeUnit.SECONDS),
        )
        // While the translator is held, the id must still be visible as translating.
        assertTrue(
            "translatingIds must retain the id while translation is in flight",
            accessor.currentState.translatingIds.contains(tapItem.id),
        )

        release.countDown()
        job.join()
        assertEquals("Привет", accessor.currentState.items.single().translatedText)
        assertFalse(accessor.currentState.translatingIds.contains(tapItem.id))
        scope.cancel()
    }

    @Test
    fun concurrentTapsRetainBothIdsUntilEachCompletes() = runBlocking {
        val scope = CoroutineScope(Dispatchers.Default + Job())
        val secondItem = tapItem.copy(id = 11, originalText = "խնդրումեմ")
        val firstStarted = CountDownLatch(1)
        val releaseFirst = CountDownLatch(1)
        val secondStarted = CountDownLatch(1)
        val releaseSecond = CountDownLatch(1)
        var callCount = 0
        val fake = FakeTranslator {
            val myCall = ++callCount
            if (myCall == 1) {
                firstStarted.countDown()
                releaseFirst.await(5, TimeUnit.SECONDS)
                "Первый"
            } else {
                secondStarted.countDown()
                releaseSecond.await(5, TimeUnit.SECONDS)
                "Второй"
            }
        }
        val sharedMutex = Mutex()
        val accessor = RecordingAccessor(
            initial = LensState(items = listOf(tapItem, secondItem)),
            translator = BlockTranslator(translator = fake),
        )
        val controller = LensTapController(accessor, sharedMutex)

        controller.markBusy(tapItem)
        controller.markBusy(secondItem)
        assertEquals(setOf(tapItem.id, secondItem.id), accessor.currentState.translatingIds)

        val jobA = translateAsync(controller, accessor, tapItem)
        assertTrue(firstStarted.await(5, TimeUnit.SECONDS))

        // Mutex serializes: jobB queues behind jobA. markBusy has already placed
        // both ids into translatingIds, so both are visibly "busy" before any
        // translation body runs — that's the <100ms tap-response guarantee.
        val jobB = translateAsync(controller, accessor, secondItem)
        assertTrue(
            "both ids must stay in translatingIds while any translation is in flight",
            accessor.currentState.translatingIds.contains(tapItem.id) &&
                accessor.currentState.translatingIds.contains(secondItem.id),
        )

        releaseFirst.countDown()
        jobA.join()
        // After A completes, A's id is gone but B's id must still be present.
        assertFalse(accessor.currentState.translatingIds.contains(tapItem.id))
        assertTrue(accessor.currentState.translatingIds.contains(secondItem.id))

        releaseSecond.countDown()
        jobB.join()

        assertEquals(emptySet<Int>(), accessor.currentState.translatingIds)
        assertEquals("Первый", accessor.currentState.items.first { it.id == tapItem.id }.translatedText)
        assertEquals("Второй", accessor.currentState.items.first { it.id == secondItem.id }.translatedText)
        scope.cancel()
    }

    // --- Fix round 1: ensure translator is called on the tap path ----------------

    @Test
    fun ensureTranslatorIsCalledBeforeLookUp() = runBlocking {
        val scope = CoroutineScope(Dispatchers.Default + Job())
        val accessor = RecordingAccessor(
            initial = LensState(items = listOf(tapItem), translatingIds = setOf(tapItem.id)),
            translator = BlockTranslator(translator = FakeTranslator { "Привет" }),
        )
        val controller = LensTapController(accessor, Mutex())

        val job = translateAsync(controller, accessor, tapItem)
        job.join()

        assertTrue(
            "ensureTranslator must be invoked on the tap path (count=${accessor.ensureCount})",
            accessor.ensureCount >= 1,
        )
        scope.cancel()
    }

    @Test
    fun ensureTranslatorCanPopulateTranslatorIfInitiallyMissing() = runBlocking {
        val scope = CoroutineScope(Dispatchers.Default + Job())
        val fake = FakeTranslator { "Привет" }
        val accessor = RecordingAccessor(
            initial = LensState(items = listOf(tapItem), translatingIds = setOf(tapItem.id)),
            translator = null, // cold start: no translator yet
        )
        accessor.ensureAction = {
            // simulate the VM's ensureTranslator populating the blockTranslator
            accessor.translator = BlockTranslator(translator = fake)
        }
        val controller = LensTapController(accessor, Mutex())

        val job = translateAsync(controller, accessor, tapItem)
        job.join()

        assertEquals(
            "ensureTranslator must have loaded the translator before lookup",
            "Привет",
            accessor.currentState.items.single().translatedText,
        )
        assertFalse(accessor.currentState.translatingIds.contains(tapItem.id))
        scope.cancel()
    }

    // --- Fix round 1: general exceptions clear the busy id ----------------------

    @Test
    fun translateFailureClearsBusyIdAndDoesNotPropagate() = runBlocking {
        val scope = CoroutineScope(Dispatchers.Default + Job())
        val accessor = RecordingAccessor(
            initial = LensState(items = listOf(tapItem), translatingIds = setOf(tapItem.id)),
            translator = BlockTranslator(translator = FakeTranslator {
                throw IllegalStateException("NMT exploded")
            }),
        )
        val controller = LensTapController(accessor, Mutex())

        val job = translateAsync(controller, accessor, tapItem)
        // Job must complete normally — the controller catches and logs the exception.
        job.join()
        assertFalse(
            "a failed translation must clear the id from translatingIds",
            accessor.currentState.translatingIds.contains(tapItem.id),
        )
        assertFalse("job must not be cancelled after a caught exception", job.isCancelled)
        scope.cancel()
    }

    @Test
    fun ensureTranslatorFailureClearsBusyIdAndDoesNotPropagate() = runBlocking {
        val scope = CoroutineScope(Dispatchers.Default + Job())
        val accessor = RecordingAccessor(
            initial = LensState(items = listOf(tapItem), translatingIds = setOf(tapItem.id)),
            translator = null,
            ensureAction = { throw RuntimeException("engine init failed") },
        )
        val controller = LensTapController(accessor, Mutex())

        val job = translateAsync(controller, accessor, tapItem)
        job.join()
        assertFalse(
            "a failed ensure must still clear the busy id",
            accessor.currentState.translatingIds.contains(tapItem.id),
        )
        assertFalse("job must not be cancelled after a caught exception", job.isCancelled)
        scope.cancel()
    }

    // --- Fix: fuzzy verify keeps tap translations across frame wobble ---------

    /**
     * Long-enough text that a 1-char substitution yields similarity ~ 0.96
     * (well above the 0.78 threshold) — i.e. the kind of OCR wobble the
     * fuzzy verify is meant to tolerate.
     *
     * The leading character is an Armenian letter (Ա, U+0531) so BlockTranslator
     * does NOT short-circuit via isLatinOnly → the FakeTranslator is actually called.
     */
    private val longTapItem = LensOverlayItem(
        id = 42,
        bbox = BoundingBox(1, 2, 3, 4),
        words = emptyList(),
        originalText = "ԱABCDEFabcdefABCDEFabcdef12", // 27 chars, Armenian Ա + ASCII
        translatedText = "ԱABCDEFabcdefABCDEFabcdef12",
        strategy = BlockStrategy.NMT_ONLY,
        isProperNoun = false,
    )

    @Test
    fun carryPreservesCorrectionCount() = runBlocking {
        val scope = CoroutineScope(Dispatchers.Default + Job())
        val oracle = object : WordOracle {
            override fun isValid(word: String) = word == "ըմպելիք"
            override fun frequency(word: String) = if (word == "ըմպելիք") 26 else 0
        }
        val item = longTapItem.copy(originalText = "մպելիք", translatedText = "մպելիք")
        val accessor = RecordingAccessor(
            initial = LensState(items = listOf(item), translatingIds = setOf(item.id)),
            translator = BlockTranslator(
                translator = FakeTranslator { "напиток" },
                normalizerProvider = { SafeNormalizer(oracle) },
            ),
        )
        val controller = LensTapController(accessor, Mutex())

        translateAsync(controller, accessor, item).join()

        val carried = accessor.carryCalls.single().second
        assertEquals("напиток", carried.translation)
        assertEquals(1, carried.correctionCount)
        assertEquals("ըմպելիք", carried.correctedText)
        assertEquals(1, accessor.currentState.items.single().correctionCount)
        scope.cancel()
    }

    @Test
    fun midTapRebuildWithSimilarTextAppliesAndCarries() = runBlocking {
        val scope = CoroutineScope(Dispatchers.Default + Job())
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        val fake = FakeTranslator {
            started.countDown()
            release.await(5, TimeUnit.SECONDS)
            "Привет"
        }
        val accessor = RecordingAccessor(
            initial = LensState(items = listOf(longTapItem), translatingIds = setOf(longTapItem.id)),
            translator = BlockTranslator(translator = fake),
        )
        val controller = LensTapController(accessor, Mutex())

        val job = translateAsync(controller, accessor, longTapItem)
        assertTrue("translator body never started", started.await(5, TimeUnit.SECONDS))

        // Simulate a frame rebuild with OCR wobble: same id, 1-char-different
        // text (similarity 1 - 1/27 ≈ 0.96). The fuzzy verify must ACCEPT.
        // The wobble: Ա (U+0531, uppercase AYB) → delays (U+0561, lowercase ayb).
        val wobbledText = "\u0561ABCDEFabcdefABCDEFabcdef12"
        val wobbledItem = longTapItem.copy(originalText = wobbledText, translatedText = wobbledText)
        accessor.currentState = accessor.currentState.copy(items = listOf(wobbledItem))

        release.countDown()
        job.join()

        assertEquals(
            "fuzzy match must apply the translation to the wobbled item",
            "Привет",
            accessor.currentState.items.single().translatedText,
        )
        assertFalse(
            "completed translations must be removed from translatingIds",
            accessor.currentState.translatingIds.contains(longTapItem.id),
        )
        // Carry must record the NEW (current) key so the next frame re-attaches.
        val carries = accessor.carryCalls
        assertEquals(
            "must carry exactly one entry: ${carries}",
            1, carries.size,
        )
        assertEquals(wobbledText, carries.single().first)
        assertEquals("Привет", carries.single().second.translation)
        scope.cancel()
    }

    @Test
    fun midTapRebuildWithDissimilarTextIsDiscarded() = runBlocking {
        val scope = CoroutineScope(Dispatchers.Default + Job())
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        val fake = FakeTranslator {
            started.countDown()
            release.await(5, TimeUnit.SECONDS)
            "Привет"
        }
        val accessor = RecordingAccessor(
            initial = LensState(items = listOf(longTapItem), translatingIds = setOf(longTapItem.id)),
            translator = BlockTranslator(translator = fake),
        )
        val controller = LensTapController(accessor, Mutex())

        val job = translateAsync(controller, accessor, longTapItem)
        assertTrue("translator body never started", started.await(5, TimeUnit.SECONDS))

        // Completely different text at the same id (similarity well below 0.78).
        // Must discard — applying would show a translation for the wrong text.
        val differentText = "ZZZZZZZZZZZZZZZZZZZZZZZZZZZ" // 27 chars
        val differentItem = longTapItem.copy(originalText = differentText, translatedText = differentText)
        accessor.currentState = accessor.currentState.copy(items = listOf(differentItem))

        release.countDown()
        job.join()

        assertNotEquals(
            "dissimilar text must NOT have the translation applied",
            "Привет",
            accessor.currentState.items.single().translatedText,
        )
        assertEquals(
            "dissimilar text must leave the item's translatedText as it was pre-verify",
            differentText,
            accessor.currentState.items.single().translatedText,
        )
        assertTrue(
            "dissimilar text must not carry",
            accessor.carryCalls.isEmpty(),
        )
        scope.cancel()
    }

    // region setLanguage — language-refresh orchestration (LensLanguageRefresh.relaunchInNewLanguage)

    private val refreshTranslated = LensOverlayItem(
        id = 7,
        bbox = BoundingBox(1, 2, 3, 4),
        words = emptyList(),
        originalText = "Բարև",
        translatedText = "Привет",
        strategy = BlockStrategy.NMT_ONLY,
        isProperNoun = false,
        correctionCount = 1,
    )

    private val refreshUntranslated = LensOverlayItem(
        id = 8,
        bbox = BoundingBox(5, 6, 7, 8),
        words = emptyList(),
        originalText = "Այսօր",
        translatedText = "Այսօր",
        strategy = BlockStrategy.NMT_ONLY,
        isProperNoun = false,
    )

    private val refreshMidTap = LensOverlayItem(
        id = 9,
        bbox = BoundingBox(9, 10, 11, 12),
        words = emptyList(),
        originalText = "Վաղը",
        translatedText = "Երեկ",
        strategy = BlockStrategy.NMT_ONLY,
        isProperNoun = false,
        correctionCount = 2,
    )

    @Test
    fun languageRefreshResetsTranslatedPlaquesAndRelaunchesOnlyThem() {
        val writer = LensStateWriter(
            LensState(
                items = listOf(refreshTranslated, refreshUntranslated, refreshMidTap),
                // 8 is an untranslated block with an in-flight tap: cancelTap
                // kills it and the refresh must clear its busy id even though
                // reset() never touches it (it is not in the translated ids).
                translatingIds = setOf(refreshUntranslated.id, refreshMidTap.id),
            ),
        )
        val jobs = JobCoordinator(CoroutineScope(Dispatchers.Default + Job()))
        val relaunched = mutableListOf<LensOverlayItem>()

        LensLanguageRefresh.relaunchInNewLanguage(jobs, writer) { relaunched += it }

        val refreshed = writer.current()
        val byId = refreshed.items.associateBy { it.id }
        assertEquals(
            "a translated plaque must drop back to the original text",
            "Բարև",
            byId.getValue(refreshTranslated.id).translatedText,
        )
        assertEquals(
            "the reset must zero the correction counter",
            0,
            byId.getValue(refreshTranslated.id).correctionCount,
        )
        assertEquals(
            "a mid-tap translated plaque must drop back to the original text too",
            "Վաղը",
            byId.getValue(refreshMidTap.id).translatedText,
        )
        assertEquals(
            "an untranslated plaque must stay untouched",
            "Այսօր",
            byId.getValue(refreshUntranslated.id).translatedText,
        )
        assertTrue(
            "cancelled taps cannot clear their own busy ids, so the refresh must clear them all",
            refreshed.translatingIds.isEmpty(),
        )
        assertEquals(
            "only translated plaques get a fresh tap pass, in items order",
            listOf(refreshTranslated.id, refreshMidTap.id),
            relaunched.map { it.id },
        )
    }

    @Test
    fun languageRefreshStalesOldTapTokens() {
        val writer = LensStateWriter(LensState(items = listOf(refreshTranslated)))
        val staleToken = writer.currentToken()
        val jobs = JobCoordinator(CoroutineScope(Dispatchers.Default + Job()))

        LensLanguageRefresh.relaunchInNewLanguage(jobs, writer) { }

        // A new generation is begun even when a plaque is translated, so an
        // old-target tap that lands after the refresh must not attach.
        assertFalse(
            "a pre-refresh token must be rejected after the refresh",
            writer.update(staleToken) { it.copy(busy = true) },
        )
        assertFalse("a rejected stale write must leave no trace", writer.current().busy)
        assertTrue(
            "the current generation must keep accepting writes",
            writer.update(writer.currentToken()) { it.copy(busy = true) },
        )
    }

    @Test
    fun languageRefreshCancelsInFlightTapJobs() = runBlocking {
        val scope = CoroutineScope(Dispatchers.Default + Job())
        val jobs = JobCoordinator(scope)
        val writer = LensStateWriter(LensState(items = listOf(refreshTranslated)))
        val started = CountDownLatch(1)
        val tap = jobs.launchTap {
            started.countDown()
            delay(60_000)
        }
        assertTrue("tap body never started", started.await(5, TimeUnit.SECONDS))

        LensLanguageRefresh.relaunchInNewLanguage(jobs, writer) { }

        assertTrue("an old-target in-flight tap must be cancelled", tap.isCancelled)
        tap.join()
        scope.cancel()
    }

    // endregion
}
