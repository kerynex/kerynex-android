package io.github.kerynex.android.modules.theme

import android.graphics.drawable.ColorDrawable
import android.view.View
import android.widget.ImageButton
import androidx.appcompat.app.AppCompatDelegate
import androidx.viewpager2.widget.ViewPager2
import io.github.kerynex.android.LauncherActivity
import io.github.kerynex.android.R
import io.github.kerynex.android.awaitView
import io.github.kerynex.android.base.Routes
import io.github.kerynex.android.front
import io.github.kerynex.android.modules.main.HomeActivity
import io.github.kerynex.android.onHost
import io.github.kerynex.android.stack
import io.github.kerynex.android.tree
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.time.Duration.Companion.seconds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class ThemeSwitchTest {
  private fun LauncherActivity.toggle() = front.tree()
    .filterIsInstance<ImageButton>()
    .firstOrNull { R.id.theme_toggle == it.id && it.isShown && it.isLaidOut }

  @Test
  fun bothDirectionsKeepLauncherAndMeTabAndPersistMode() = onHost {
    lateinit var original: LauncherActivity
    onActivity { host ->
      original = host
      host.stack.replaceRoot(HomeActivity(Routes.SETTINGS), emptyList(), true)
    }
    awaitView("Me theme button") { null != toggle() }
    val mode = AppCompatDelegate.getDefaultNightMode()
      .takeUnless { AppCompatDelegate.MODE_NIGHT_UNSPECIFIED == it } ?: AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
    val preferences = original.preferences
    val saved = runBlocking { preferences.currentSettings().nightMode }
    val initialDark = original.isNightMode
    try {
      for (dark in listOf(!initialDark, initialDark)) {
        onActivity { host ->
          val button = checkNotNull(host.toggle())
          val action = if (dark) R.string.theme_switch_night else R.string.theme_switch_day
          assertEquals(host.getString(action), button.contentDescription)
          val before = host.colors.background
          assertTrue(button.performClick())
          assertNotEquals(before, host.colors.background)
        }
        awaitView("new theme and icon") {
          val icon = toggle()?.drawable as? DayNightDrawable
          dark == isNightMode && dark == icon?.dark && icon?.sunFraction == (if (dark) 1f else 0f)
        }
        onActivity { host ->
          assertSame(original, host)
          val pager = host.front.tree()
            .filterIsInstance<ViewPager2>()
            .first()
          assertEquals(3, pager.currentItem)
          assertEquals(listOf(Routes.MAIN), host.stack.routes)
          assertEquals(host.getColor(R.color.kx_primary), host.colors.primary)
          val bar = checkNotNull(host.toggle()).parent as View
          assertEquals(host.colors.elevatedSurface, (bar.background as ColorDrawable).color)
          if (dark) {
            val stage = host.stack
            assertTrue(stage.paddingTop > 0)
            val pixels = android.graphics.Bitmap.createBitmap(2, stage.paddingTop, android.graphics.Bitmap.Config.ARGB_8888)
            stage.background.draw(android.graphics.Canvas(pixels))
            assertEquals((bar.background as ColorDrawable).color, pixels.getPixel(1, stage.paddingTop - 1))
            pixels.recycle()
            assertTrue(android.graphics.Color.luminance(host.colors.elevatedSurface) >
              android.graphics.Color.luminance(host.colors.surfaceVariant))
          } else {
            assertEquals(host.colors.surface, host.colors.elevatedSurface)
          }
        }
        runBlocking {
          withTimeout(5.seconds) { preferences.settings.first { it.nightMode == dark } }
        }
      }
    } finally {
      runBlocking { preferences.setNightMode(saved) }
      onActivity { AppCompatDelegate.setDefaultNightMode(mode) }
    }
  }
}
