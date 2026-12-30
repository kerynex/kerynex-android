package io.github.kerynex.android.modules.login

import android.animation.ValueAnimator
import android.view.View
import android.widget.FrameLayout
import androidx.core.view.doOnPreDraw
import io.github.kerynex.android.awaitView
import io.github.kerynex.android.base.Routes
import io.github.kerynex.android.front
import io.github.kerynex.android.ktv.base.VirtualActivity
import io.github.kerynex.android.onHost
import io.github.kerynex.android.stack
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

class LoginMotionTest {
  private class Page : VirtualActivity() {
    override val route = "test"
    override fun onCreate() = FrameLayout(context)
  }

  @Test
  fun rootReplacementSlidesLoginOverTheOldPageThenDownOverTheNewOne() = onHost {
    assumeTrue(ValueAnimator.areAnimatorsEnabled())
    var firstY = 0f
    var entered = false
    var exited = false
    lateinit var login: View
    onActivity { host ->
      host.authenticate(false)
      login = host.front
      login.doOnPreDraw { firstY = login.translationY }
      host.stack.afterPageMotion { entered = true }
    }
    awaitView("login entered") { entered }
    onActivity { host ->
      assertTrue(0f < firstY)
      assertEquals(0f, login.translationY, 0f)
      assertEquals(0f, login.translationX, 0f)
      assertEquals(listOf(Routes.LOGIN), host.stack.routes)
      host.stack.replaceRoot(Page(), emptyList(), true)
      assertEquals(listOf("test"), host.stack.routes)
      host.stack.afterPageMotion { exited = true }
    }
    awaitView("login exited") { exited }
    onActivity { host ->
      assertEquals(host.stack.height.toFloat(), login.translationY, 1f)
      assertEquals(0f, login.translationX, 0f)
      assertFalse(login.isAttachedToWindow)
      assertEquals(1, host.stack.childCount)
    }
  }
}
