package io.github.kerynex.android.modules.intro

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.viewpager2.widget.ViewPager2
import io.github.kerynex.android.*
import io.github.kerynex.android.base.Routes
import io.github.kerynex.android.ktv.dpi
import io.github.kerynex.android.modules.login.LoginActivity
import io.github.kerynex.android.modules.theme.colors
import org.junit.Assert.*
import org.junit.Test

class IntroActivityTest {
  @Test
  fun swipingAndReversingKeepOneIllustrationAndStartReplacesTheRoot() = onHost {
    lateinit var pager: ViewPager2
    lateinit var artwork: IntroArtwork
    onActivity { host ->
      if (host.stack.currentActivity !is IntroActivity) {
        host.stack.close()
        host.stack.bind(IntroActivity(), emptyList())
        host.stack.start()
      }
      pager = host.front.tree().filterIsInstance<ViewPager2>().single()
      artwork = host.front.tree().filterIsInstance<IntroArtwork>().single()
      assertEquals(4, pager.adapter?.itemCount)
      assertEquals(32.dpi, host.front.paddingBottom)
      assertEquals(View.INVISIBLE, host.button(R.string.intro_start).visibility)
    }
    awaitView("intro layout") { pager.isLaidOut && artwork.isLaidOut }
    for (index in listOf(1, 2, 1, 2, 3)) {
      onActivity { pager.setCurrentItem(index, true) }
      awaitView("intro page $index") {
        ViewPager2.SCROLL_STATE_IDLE == pager.scrollState && index.toFloat() == artwork.position &&
          null != front.text(getString(IntroStep.entries[index].title))
      }
      onActivity { host ->
        assertSame(artwork, host.front.tree().filterIsInstance<IntroArtwork>().single())
        val button = host.button(R.string.intro_start)
        assertEquals(3 == index, button.isShown && button.isEnabled)
      }
    }
    onActivity { assertTrue(it.button(R.string.intro_start).performClick()) }
    awaitView("login root") { stack.currentActivity is LoginActivity }
    onActivity { assertEquals(listOf(Routes.LOGIN), it.stack.routes) }
    recreate()
    awaitView("intro completion survives recreation") { stack.currentActivity is LoginActivity }
  }

  @Test
  fun partialSwipesRenderDistinctReversibleShapes() = onMain { context ->
    val art = IntroArtwork(context)
    art.layout(0, 0, 240, 240)
    fun frame(position: Float): Bitmap {
      val bitmap = Bitmap.createBitmap(240, 240, Bitmap.Config.ARGB_8888)
      art.position = position
      art.draw(Canvas(bitmap))
      return bitmap
    }

    for (page in 0 until IntroStep.entries.lastIndex) {
      val before = frame(page.toFloat())
      val during = frame(page + .5f)
      val after = frame(page + 1f)
      assertFalse(during.sameAs(before))
      assertFalse(during.sameAs(after))
      assertTrue(during.sameAs(frame(page + .5f)))
      assertTrue(before.sameAs(frame(page.toFloat())))
    }
    val agent = frame(IntroStep.AGENTS.ordinal.toFloat())
    val palette = context.colors
    // The sparkle has pointed arms and curved cut-ins, while the eyes and smile remain intact.
    assertEquals(palette.primary, agent.getPixel(112, 44))
    assertEquals(palette.primary, agent.getPixel(120, 36))
    assertNotEquals(palette.primary, agent.getPixel(114, 38))
    assertEquals(palette.onPrimary, agent.getPixel(92, 112))
    assertEquals(palette.onPrimary, agent.getPixel(148, 112))
    assertEquals(palette.onPrimary, agent.getPixel(120, 145))
  }
}
