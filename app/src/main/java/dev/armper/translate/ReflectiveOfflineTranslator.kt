package dev.armper.translate

import java.io.File
import java.lang.reflect.Method

/**
 * Temporary bridge to the unlicensed `offline-translator` AAR.
 *
 * The AAR is included only when `app/app/libs/offline-translator.aar` exists locally. This class
 * uses reflection so the rest of the app compiles and runs without the AAR (OCR still works).
 * It must not be shipped in a release until the AAR is replaced by a clean CTranslate2 JNI build.
 */
class ReflectiveOfflineTranslator(
    private val modelRoot: File,
    private val nThreads: Int = 4,
    private val beamSize: Int = 4,
    private val maxDecodingLength: Int = 256,
) : Translator {

    override val name: String = "OPUS-MT / CTranslate2"

    var lastError: String? = null
        private set

    private var delegate: Any? = null
    private var translateTextMethod: Method? = null
    private var translateLinesMethod: Method? = null
    private var preloadMethod: Method? = null
    private var closeMethod: Method? = null
    private val loadedPairs = mutableSetOf<String>()

    val availableTargets: Set<String>
        get() = ModelLocator.availableTargets(modelRoot)

    @Synchronized
    fun initialize(): Boolean {
        if (delegate != null) return true
        return try {
            val translatorClass = Class.forName(TRANSLATOR_CLASS)
            val configClass = Class.forName(CONFIG_CLASS)
            val backendClass = Class.forName(BACKEND_CLASS)
            val marian = backendClass.enumConstants
                ?.map { it as Enum<*> }
                ?.firstOrNull { it.name == "MARIAN" }
                ?: throw IllegalStateException("TranslationBackend.MARIAN not found")

            val configConstructor = configClass.getConstructor(
                String::class.java,
                String::class.java,
                String::class.java,
                backendClass,
                Integer.TYPE,
                Integer.TYPE,
                java.lang.Boolean.TYPE,
                java.lang.Boolean.TYPE,
                Integer.TYPE,
                Integer.TYPE,
                java.util.List::class.java,
                String::class.java,
                java.lang.Boolean.TYPE,
            )
            val config = configConstructor.newInstance(
                null,
                modelRoot.absolutePath,
                null,
                marian,
                0,
                nThreads,
                false,
                false,
                beamSize,
                maxDecodingLength,
                listOf("en"),
                null,
                false,
            )
            val translator = translatorClass.getConstructor(configClass).newInstance(config)
            delegate = translator
            translateTextMethod = translatorClass.getMethod(
                "translateText",
                String::class.java,
                String::class.java,
                String::class.java,
            )
            translateLinesMethod = translatorClass.getMethod(
                "translateLines",
                java.util.List::class.java,
                String::class.java,
                String::class.java,
            )
            preloadMethod = translatorClass.getMethod(
                "preloadPair",
                String::class.java,
                String::class.java,
            )
            closeMethod = translatorClass.getMethod("close")
            true
        } catch (t: Throwable) {
            lastError = t.message ?: t.javaClass.simpleName
            false
        }
    }

    fun isAvailable(): Boolean = initialize() && availableTargets.isNotEmpty()

    @Synchronized
    override fun preload(source: String, target: String): Boolean {
        if (!initialize()) return false
        val key = "$source-$target"
        if (loadedPairs.contains(key)) return true
        return try {
            val ok = preloadMethod!!.invoke(delegate, source, target) as Boolean
            if (ok) loadedPairs += key
            ok
        } catch (t: Throwable) {
            lastError = t.message ?: t.javaClass.simpleName
            false
        }
    }

    override fun translate(text: String, source: String, target: String): String {
        if (!initialize()) {
            throw IllegalStateException("Переводчик недоступен: ${lastError ?: "unknown"}")
        }
        if (!preload(source, target)) {
            throw IllegalStateException("Не удалось загрузить модель $source-$target")
        }
        val active = delegate ?: throw IllegalStateException("Переводчик недоступен")
        val result = translateTextMethod!!.invoke(active, text, source, target)
            ?: throw IllegalStateException("Пустой результат перевода")
        return extractText(result)
    }

    override fun translateLines(lines: List<String>, source: String, target: String): List<String> {
        if (lines.isEmpty()) return emptyList()
        if (!initialize()) {
            throw IllegalStateException("Переводчик недоступен: ${lastError ?: "unknown"}")
        }
        if (!preload(source, target)) {
            throw IllegalStateException("Не удалось загрузить модель $source-$target")
        }

        val active = delegate ?: throw IllegalStateException("Переводчик недоступен")
        val result = translateLinesMethod!!.invoke(active, lines, source, target)
            ?: throw IllegalStateException("Пустой результат перевода")
        val ok = result.javaClass.getMethod("getOk").invoke(result) as Boolean
        if (!ok) {
            val error = result.javaClass.getMethod("getError").invoke(result) as? String
            throw IllegalStateException(error ?: "Ошибка перевода")
        }

        @Suppress("UNCHECKED_CAST")
        val translated = result.javaClass.getMethod("getLines").invoke(result) as? List<String>
        return if (translated != null && translated.size == lines.size) {
            translated
        } else {
            lines.map { translate(it, source, target) }
        }
    }

    private fun extractText(result: Any): String {
        val ok = result.javaClass.getMethod("getOk").invoke(result) as Boolean
        if (!ok) {
            val error = result.javaClass.getMethod("getError").invoke(result) as? String
            throw IllegalStateException(error ?: "Ошибка перевода")
        }
        return result.javaClass.getMethod("getTranslatedText").invoke(result) as String
    }

    @Synchronized
    override fun close() {
        runCatching { closeMethod?.invoke(delegate) }
        delegate = null
        translateTextMethod = null
        translateLinesMethod = null
        preloadMethod = null
        closeMethod = null
        loadedPairs.clear()
    }

    companion object {
        private const val TRANSLATOR_CLASS = "com.offlinetranslator.OfflineTranslator"
        private const val CONFIG_CLASS = "com.offlinetranslator.PipelineConfig"
        private const val BACKEND_CLASS = "com.offlinetranslator.TranslationBackend"
    }
}
