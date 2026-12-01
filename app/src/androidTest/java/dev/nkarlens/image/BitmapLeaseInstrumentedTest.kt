package dev.nkarlens.image

import android.graphics.Bitmap
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BitmapLeaseInstrumentedTest {
    @Test
    fun retireDoesNotRecycleWhileAcquired() {
        val bitmap = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888)
        val lease = RefCountedLease(bitmap) { if (!it.isRecycled) it.recycle() }
        val acquired = lease.acquire()!!
        lease.retire()
        assertFalse(bitmap.isRecycled)
        lease.release()
        assertTrue(bitmap.isRecycled)
    }
}
