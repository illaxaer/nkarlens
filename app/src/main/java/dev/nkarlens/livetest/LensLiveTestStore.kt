package dev.nkarlens.livetest

import java.io.File
import java.io.IOException

/** Writes live-test reports under `<root>/lens-live/`. */
class LensLiveTestStore(private val root: File) {
    fun write(timestampMs: Long, json: String): File {
        val directory = File(root, "lens-live")
        if (!directory.isDirectory && !directory.mkdirs() && !directory.isDirectory) {
            throw IOException("Cannot create $directory")
        }
        val file = File(directory, "live-$timestampMs.json")
        file.writeText(json)
        return file
    }
}
