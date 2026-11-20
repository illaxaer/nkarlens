package dev.nkarlens.ocr

import android.graphics.Bitmap
import android.graphics.Color
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.nkarlens.ocr.paddle.PaddleOcrEngine
import org.junit.After
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PaddleOcrEngineSmokeTest {
    private var engine: PaddleOcrEngine? = null

    @Test
    fun initializesAndRecognizesTinyBitmap() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val e = PaddleOcrEngine(context)
        engine = e
        e.initialize()
        val bmp = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(Color.WHITE)
        val result = e.recognize(bmp)
        assertNotNull(result)
    }

    @After
    fun tearDown() {
        engine?.close()
        engine = null
    }
}
