package io.github.kerynex.android.util

import android.os.Build
import androidx.appcompat.app.AppCompatDelegate
import androidx.test.platform.app.InstrumentationRegistry
import io.github.kerynex.android.KerynexApp
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class LanguageSelectionTest {
    @Test
    fun selectionAppliesLocalesAndCanReturnToSystem() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as KerynexApp
        val manager = app.localeManager
        if (Build.VERSION.SDK_INT < 33) {
            runBlocking {
                val original = manager.selectedLocale.first()
                try {
                    for (tag in listOf("zh-CN", "en", LocaleManager.SYSTEM)) {
                        manager.setLocale(tag)
                        val expected = if (tag == LocaleManager.SYSTEM) "" else tag
                        assertEquals(expected, AppCompatDelegate.getApplicationLocales().toLanguageTags())
                        assertEquals(tag, manager.selectedLocale.first())
                    }
                } finally {
                    manager.setLocale(original)
                }
            }
            return
        }

        val platform = checkNotNull(app.getSystemService(android.app.LocaleManager::class.java))
        val original = platform.applicationLocales
        try {
            runBlocking {
                for (tag in listOf("zh-CN", "en", LocaleManager.SYSTEM)) {
                    manager.setLocale(tag)
                    val expected = if (tag == LocaleManager.SYSTEM) "" else tag
                    assertEquals(expected, platform.applicationLocales.toLanguageTags())
                    assertEquals(tag, manager.selectedLocale.first())
                }
            }
        } finally {
            platform.applicationLocales = original
            manager.refreshSelection()
        }
    }
}
