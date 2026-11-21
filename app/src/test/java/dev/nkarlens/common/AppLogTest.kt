package dev.nkarlens.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class AppLogTest {

    @get:Rule
    val folder = TemporaryFolder()

    @Before
    fun setUp() {
        AppLog.resetForTest()
    }

    @Test
    fun formatLineMatchesSpec() {
        val ts = LocalDateTime
            .parse("2026-11-21T14:03:22.123")
            .toInstant(ZoneOffset.UTC)
            .toEpochMilli()

        assertEquals(
            "2026-11-21T14:03:22.123 INFO CAM открываю",
            AppLog.formatLine(ts, AppLog.Level.INFO, "CAM", "открываю"),
        )
    }

    @Test
    fun ioFailureNeverThrowsToCallerAndStillMirrors() {
        // The dir path is occupied by a regular file: mkdirs() fails and
        // every appendText() throws (the JVM stand-in for a full disk).
        // A logger must never take down the host app, and the logcat
        // mirror must still fire so the line is not lost entirely.
        val blocker = folder.newFile("blocker")
        val mirrored = mutableListOf<String>()
        AppLog.init(
            LogFileStore(blocker, "t.log", 100),
        ) { level, tag, _ -> mirrored += "$level/$tag" }

        AppLog.i("T", "line one")
        AppLog.e("T", "line two", RuntimeException("boom"))

        assertEquals(listOf("INFO/T", "ERROR/T"), mirrored)
    }

    @Test
    fun debugFilteredAtInfo() {
        val dir = folder.newFolder()
        AppLog.init(LogFileStore(dir, "f.log", 1_000_000))

        AppLog.d("T", "hidden")
        assertFalse(File(dir, "f.log").exists())

        AppLog.i("T", "visible")
        val text = File(dir, "f.log").readText()
        assertTrue(text.contains(" INFO T visible"))
    }

    @Test
    fun errorIncludesExceptionClassMessageAndStack() {
        val dir = folder.newFolder()
        AppLog.init(LogFileStore(dir, "f.log", 1_000_000))

        AppLog.e("CAM", "провал", RuntimeException("boom"))

        val lines = File(dir, "f.log").readLines()
        assertTrue(lines.isNotEmpty())
        assertTrue(
            "first line must carry exception class and message",
            lines.first().contains("ERROR CAM провал java.lang.RuntimeException: boom"),
        )
        val stack = lines.drop(1)
        assertTrue("stack must have several frames", stack.size >= 3)
        stack.forEach { frame ->
            assertTrue("frame must be a tab-indented stack line: $frame", frame.startsWith("\tat "))
        }
        assertTrue(
            "stack must include the throwing test frame",
            stack.any { it.contains("AppLogTest") },
        )
    }

    @Test
    fun rotationKeepsAtMostTenFiles() {
        val dir = folder.newFolder()
        val store = LogFileStore(dir, "t.log", maxBytes = 40, keepCount = 10)
        fun entry(i: Int) = "e%02d ".format(i) + "x".repeat(16)

        repeat(30) { i -> store.append(entry(i + 1)) }

        val names = dir.listFiles()!!.map { it.name }.toSet()
        assertEquals(
            "exactly ten files: current plus .1..`.9",
            setOf("t.log") + (1..9).map { "t.log.$it" },
            names,
        )

        val currentText = store.currentFile().readText()
        assertTrue(currentText.contains(entry(29)))
        assertTrue(currentText.contains(entry(30)))

        val newestRotated = store.rotatedFile(1).readText()
        assertTrue(newestRotated.contains(entry(28)))

        assertTrue("oldest surviving rotated file exists", store.rotatedFile(9).exists())

        val all = dir.listFiles()!!.map { it.readText() }.joinToString("")
        assertFalse("entry 1 must be deleted", all.contains(entry(1)))
        assertFalse("entry 10 must be deleted", all.contains(entry(10)))
    }

    @Test
    fun logBeforeInitIsIgnoredWithoutThrowing() {
        // After resetForTest() the store is null; logging must be a no-op.
        AppLog.d("T", "no store")
        AppLog.i("T", "no store")
        AppLog.w("T", "no store")
        AppLog.e("T", "no store", IllegalStateException("no store"))
    }

    @Test
    fun concurrentAppendsKeepLinesIntact() {
        val dir = folder.newFolder()
        AppLog.init(LogFileStore(dir, "f.log", 10_000_000))

        val threads = 4
        val perThread = 200
        val executor = Executors.newFixedThreadPool(threads)
        val startGate = CountDownLatch(1)
        val done = CountDownLatch(threads)
        repeat(threads) { t ->
            executor.execute {
                startGate.await()
                repeat(perThread) { k ->
                    AppLog.i("T$t", "m-$t-$k " + "y".repeat(30))
                }
                done.countDown()
            }
        }
        startGate.countDown()
        assertTrue(done.await(10, TimeUnit.SECONDS))
        executor.shutdown()

        val lines = File(dir, "f.log").readLines()
        assertEquals(threads * perThread, lines.size)
        val pattern =
            Regex("\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}\\.\\d{3} INFO T\\d m-\\d-\\d{1,3} y{30}")
        lines.forEach { line ->
            assertTrue("corrupted line: $line", pattern.matches(line))
        }
    }
}
