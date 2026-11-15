package dev.nkarlens

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.nkarlens.translate.ModelLocator
import dev.nkarlens.translate.NativeTranslatorFactory
import dev.nkarlens.translate.Translator
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assume.assumeNotNull
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TranslationSmokeTest {

    private var translator: Translator? = null

    @Test
    fun translatesShortArmenianPhrase() {
        val context: Context = ApplicationProvider.getApplicationContext()
        val root = ModelLocator.nmtRoot(context)

        assumeTrue(
            "No complete hy-ru model pack is available",
            ModelLocator.availableTargets(root).contains("ru"),
        )

        val created = NativeTranslatorFactory.create(root)
        assumeNotNull("Native translator could not be created", created)
        val active = created!!

        translator = active
        val result = active.translate("Բարեւ", "hy", "ru")
        assertFalse("Translated result must not be blank", result.isBlank())
    }

    @After
    fun tearDown() {
        translator?.close()
        translator = null
    }
}
