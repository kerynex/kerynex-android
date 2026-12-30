package io.github.kerynex.android

import android.os.Build
import android.view.View
import android.view.WindowManager.LayoutParams
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import io.github.kerynex.android.base.BaseActivity
import io.github.kerynex.android.base.Routes
import io.github.kerynex.android.modules.login.LoginActivity
import io.github.kerynex.android.modules.settings.AboutActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyboardInsetsTest {
  @Test
  fun onlyLoginResizesAndItsWindowModeReturnsAfterBack() = onHost {
    onActivity { host ->
      val pages = host.stack
      if (pages.currentActivity !is LoginActivity) {
        pages.close()
        pages.bind(LoginActivity(), emptyList())
        pages.start()
      }
      val login = pages.currentActivity
      assertKeyboardPolicy(host, LayoutParams.SOFT_INPUT_ADJUST_RESIZE)

      host.navigate(Routes.ABOUT)
      assertTrue(pages.currentActivity is AboutActivity)
      assertKeyboardPolicy(host, LayoutParams.SOFT_INPUT_ADJUST_NOTHING)

      assertTrue(pages.onBackPressed())
      assertSame(login, pages.currentActivity)
      assertKeyboardPolicy(host, LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
    }
  }

  private fun assertKeyboardPolicy(host: LauncherActivity, adjustment: Int) {
    val pages = host.stack
    val page = pages.currentActivity as BaseActivity
    assertEquals(adjustment, host.window.attributes.softInputMode and LayoutParams.SOFT_INPUT_MASK_ADJUST)
    val bars = Insets.of(8, 24, 12, 16)
    val height = pages.height
    for (keyboard in intArrayOf(0, 144, 8, 0)) {
      val value = WindowInsetsCompat.Builder()
        .setInsets(WindowInsetsCompat.Type.systemBars(), bars)
        .setVisible(WindowInsetsCompat.Type.systemBars(), true)
        .setInsets(WindowInsetsCompat.Type.ime(), Insets.of(0, 0, 0, keyboard))
        .setVisible(WindowInsetsCompat.Type.ime(), 0 < keyboard)
        .build()
      val bottom = if (LayoutParams.SOFT_INPUT_ADJUST_RESIZE == adjustment) maxOf(bars.bottom, keyboard) else bars.bottom
      assertEquals(bottom, page.insets(value, bars.bottom, keyboard))
      // API 26–29 lose the separate IME type when compat insets cross the framework boundary.
      if (Build.VERSION_CODES.R <= Build.VERSION.SDK_INT) {
        ViewCompat.dispatchApplyWindowInsets(pages, value)
        assertEquals(bars.left, pages.paddingLeft)
        assertEquals(bars.top, pages.paddingTop)
        assertEquals(bars.right, pages.paddingRight)
        assertEquals(bottom, pages.paddingBottom)
        // Measure before the next frame can replace the synthetic insets with the actual window's.
        pages.measure(
          View.MeasureSpec.makeMeasureSpec(pages.width, View.MeasureSpec.EXACTLY),
          View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY)
        )
        pages.layout(pages.left, pages.top, pages.right, pages.bottom)
        assertEquals(height - bars.top - bottom, host.front.height)
      }
    }
  }
}
