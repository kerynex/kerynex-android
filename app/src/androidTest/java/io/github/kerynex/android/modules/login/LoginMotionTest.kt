package io.github.kerynex.android.modules.login

import android.animation.ValueAnimator
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.view.View
import android.view.View.MeasureSpec
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.widget.FrameLayout
import androidx.core.view.doOnPreDraw
import io.github.kerynex.android.awaitView
import io.github.kerynex.android.base.Routes
import io.github.kerynex.android.front
import io.github.kerynex.android.ktv.base.VirtualActivity
import io.github.kerynex.android.ktv.dpi
import io.github.kerynex.android.onHost
import io.github.kerynex.android.onMain
import io.github.kerynex.android.stack
import io.github.kerynex.android.widgets.scroll
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

class LoginMotionTest {
  private class TestActivity : VirtualActivity() {
    override val route = "test"
    override fun onCreate() = FrameLayout(context)
  }

  @Test
  fun contentMovesUpAsAGroupAndStaysReachableInShortViewports() = onMain { context ->
    val group = View(context)
    val viewport = LoginViewport(context)
    viewport.addView(group, MATCH_PARENT, 360.dpi)
    val scroll = context.scroll(viewport)
    for (height in listOf(720.dpi, 420.dpi, 300.dpi, 720.dpi)) {
      scroll.measure(MeasureSpec.makeMeasureSpec(640.dpi, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY))
      scroll.layout(0, 0, 640.dpi, height)
      assertEquals(360.dpi, group.height)
      assertEquals(((height - group.height) / 2 - 64.dpi).coerceAtLeast(0), group.top)
      if (height < group.height) {
        scroll.scrollTo(0, group.height)
        assertEquals(group.height - height, scroll.scrollY)
      } else {
        assertEquals(0, scroll.scrollY)
      }
    }
  }

  @Test
  fun rootReplacementSlidesLoginOverTheOldPageThenDownOverTheNewOne() = onHost {
    assumeTrue(ValueAnimator.areAnimatorsEnabled())
    var firstY = 0f
    var firstAlpha = 0f
    var firstOpacity = 0
    var entered = false
    var exited = false
    lateinit var login: View
    onActivity { host ->
      host.authenticate(false)
      login = host.front
      login.doOnPreDraw {
        firstY = login.translationY
        firstAlpha = login.alpha
        val pixel = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
        login.draw(Canvas(pixel))
        firstOpacity = Color.alpha(pixel.getPixel(0, 0))
      }
      host.stack.afterPageMotion { entered = true }
    }
    awaitView("login entered") { entered }
    onActivity { host ->
      assertTrue(0f < firstY)
      assertEquals(1f, firstAlpha, 0f)
      assertEquals(255, firstOpacity)
      assertEquals(0f, login.translationY, 0f)
      assertEquals(0f, login.translationX, 0f)
      assertEquals(listOf(Routes.LOGIN), host.stack.routes)
      host.stack.replaceRoot(TestActivity(), emptyList(), true)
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
