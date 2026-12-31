package io.github.kerynex.android.util

import android.content.pm.ActivityInfo
import android.os.Build
import android.view.View
import androidx.appcompat.app.AppCompatDelegate
import androidx.test.platform.app.InstrumentationRegistry
import androidx.viewpager2.widget.ViewPager2
import io.github.kerynex.android.KerynexApp
import io.github.kerynex.android.LauncherActivity
import io.github.kerynex.android.R
import io.github.kerynex.android.awaitView
import io.github.kerynex.android.base.Routes
import io.github.kerynex.android.front
import io.github.kerynex.android.modules.main.HomeActivity
import io.github.kerynex.android.onHost
import io.github.kerynex.android.stack
import io.github.kerynex.android.text
import io.github.kerynex.android.tree
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class LanguageSelectionTest {
  @Test
  fun firstLanguageChangeKeepsTheHostAndMeTab() = onHost {
    lateinit var originalHost: LauncherActivity
    lateinit var home: HomeActivity
    lateinit var pager: ViewPager2
    onActivity { host ->
      originalHost = host
      // Emulators may omit the extra screenLayout change seen on physical devices.
      val expected = ActivityInfo.CONFIG_LOCALE or ActivityInfo.CONFIG_LAYOUT_DIRECTION or ActivityInfo.CONFIG_SCREEN_LAYOUT
      val info = host.packageManager.getActivityInfo(host.componentName, 0)
      assertEquals(expected, info.configChanges and expected)
      home = HomeActivity(Routes.SETTINGS)
      host.stack.run {
        close()
        bind(home, emptyList())
        start()
      }
      pager = host.front.tree()
        .filterIsInstance<ViewPager2>()
        .first()
    }
    awaitView("Me tab") { 3 == pager.currentItem && pager.isLaidOut }
    val manager = (originalHost.application as KerynexApp).localeManager
    val original = runBlocking { manager.selectedLocale.first() }
    val chinese = "zh" == originalHost.resources.configuration.locales[0].language
    val target = if (chinese) "en" else "zh"
    val option = if (chinese) R.string.language_en else R.string.language_zh
    try {
      onActivity { home.navigateTo(Routes.LANGUAGE_SETTINGS) }
      awaitView("language options") { null != front.text(getString(option)) && 1f == front.alpha }
      onActivity { host ->
        val label = checkNotNull(host.front.text(host.getString(option)))
        val row = generateSequence<View>(label) { it.parent as? View }
          .first { it.isClickable }
        assertTrue(row.performClick())
      }
      awaitView("updated host resources") { target == resources.configuration.locales[0].language }
      onActivity { host ->
        assertSame(originalHost, host)
        assertSame(home, host.stack.currentActivity)
        assertTrue(pager.isAttachedToWindow)
        assertEquals(3, pager.currentItem)
      }
    } finally {
      runBlocking { manager.setLocale(original) }
    }
  }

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
            assertEquals(expected, AppCompatDelegate.getApplicationLocales()
              .toLanguageTags())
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
