package dev.nkarlens.common

import java.io.File
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/**
 * Журнал приложения: пишет строки в [LogFileStore] (файлы в filesDir/logs)
 * и зеркалирует их в logcat через переданное при [init] замыкание.
 * Чистый JVM-код без Android-зависимостей, покрывается unit-тестами.
 */
object AppLog {

    enum class Level { DEBUG, INFO, WARN, ERROR }

    @Volatile
    internal var minLevel = Level.INFO

    @Volatile
    private var store: LogFileStore? = null

    @Volatile
    private var mirror: (Level, String, String) -> Unit = { _, _, _ -> }

    private val formatter: DateTimeFormatter = DateTimeFormatter
        .ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS")
        .withZone(ZoneOffset.UTC)

    fun init(store: LogFileStore, mirror: (Level, String, String) -> Unit = { _, _, _ -> }) {
        this.store = store
        this.mirror = mirror
    }

    /** Только для тестов: возвращает объект в состояние «до init». */
    internal fun resetForTest() {
        store = null
        mirror = { _, _, _ -> }
        minLevel = Level.INFO
    }

    fun d(tag: String, message: String) = log(Level.DEBUG, tag, message, null)

    fun i(tag: String, message: String) = log(Level.INFO, tag, message, null)

    fun w(tag: String, message: String) = log(Level.WARN, tag, message, null)

    fun e(tag: String, message: String, error: Throwable? = null) =
        log(Level.ERROR, tag, message, error)

    private fun log(level: Level, tag: String, message: String, error: Throwable?) {
        if (level.ordinal < minLevel.ordinal) return
        val target = store ?: return
        val block = if (error != null) {
            formatLine(target.now(), level, tag, "$message $error") +
                "\n" + error.stackTrace.joinToString("\n") { "\tat $it" }
        } else {
            formatLine(target.now(), level, tag, message)
        }
        // Логгер не имеет права ронять приложение: полный диск, битый
        // filesDir или падающее зеркало глотаются; строка остаётся хотя бы
        // в logcat, если файл недоступен.
        runCatching { target.append(block) }
        runCatching { mirror(level, tag, block) }
    }

    /**
     * Формат по спецификации: `2026-11-21T14:03:22.123 INFO CAM сообщение` —
     * ISO-время с миллисекундами без смещения зоны, уровень, тег, сообщение.
     */
    internal fun formatLine(timestampMs: Long, level: Level, tag: String, message: String): String =
        "${formatter.format(Instant.ofEpochMilli(timestampMs))} $level $tag $message"
}

/**
 * Каталог журнала с ротацией по размеру: текущий файл плюс
 * [keepCount] - 1 сдвинутых копий (`.1` — новейшая, `.` + (keepCount - 1) — старейшая).
 * Все записи идут через один [synchronized]-путь, поэтому строки
 * из параллельных потоков не перемешиваются.
 */
class LogFileStore(
    private val dir: File,
    private val baseName: String,
    private val maxBytes: Long,
    private val keepCount: Int = 10,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    /** Форма из плана (Task 2): четыре позиционных аргумента, keepCount по умолчанию. */
    constructor(dir: File, baseName: String, maxBytes: Long, clock: () -> Long) :
        this(dir, baseName, maxBytes, 10, clock)

    private val lock = Any()

    fun currentFile(): File = File(dir, baseName)

    fun rotatedFile(index: Int): File = File(dir, "$baseName.$index")

    internal fun now(): Long = clock()

    fun append(line: String) {
        synchronized(lock) {
            dir.mkdirs()
            if (currentFile().length() > maxBytes) rotate()
            currentFile().appendText(line + "\n", Charsets.UTF_8)
        }
    }

    private fun rotate() {
        rotatedFile(keepCount - 1).delete()
        for (i in keepCount - 2 downTo 1) {
            rotatedFile(i).renameTo(rotatedFile(i + 1))
        }
        currentFile().renameTo(rotatedFile(1))
    }
}
