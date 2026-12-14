package dev.nkarlens.livetest

import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LensLiveTestStoreTest {
    @Test
    fun writesJsonUnderLensLiveDirectory() {
        val root = Files.createTempDirectory("lens-live-test").toFile()
        try {
            val file = LensLiveTestStore(root).write(123L, """{"result":"pass"}""")
            assertEquals("live-123.json", file.name)
            assertEquals("lens-live", file.parentFile!!.name)
            assertEquals("""{"result":"pass"}""", file.readText())
            assertTrue(file.parentFile!!.isDirectory)
        } finally {
            root.deleteRecursively()
        }
    }
}
