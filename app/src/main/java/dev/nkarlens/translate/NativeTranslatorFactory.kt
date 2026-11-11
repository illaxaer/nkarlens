package dev.nkarlens.translate

import java.io.File

object NativeTranslatorFactory {

    /**
     * Returns null when no complete model pack exists or the native library is unavailable.
     * Callers keep working through the parser-only / no-translation path in that case.
     */
    fun create(root: File, nThreads: Int = 4): Translator? {
        if (ModelLocator.availableTargets(root).isEmpty()) return null
        val bridge = JniNativeBridge.createIfAvailable() ?: return null
        return NativeTranslator(bridge, root, nThreads)
    }
}
