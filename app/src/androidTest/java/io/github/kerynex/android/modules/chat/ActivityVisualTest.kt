package io.github.kerynex.android.modules.chat

import android.animation.ValueAnimator
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import io.github.kerynex.android.R
import io.github.kerynex.android.awaitView
import io.github.kerynex.android.modules.search.SearchCloseDrawable
import io.github.kerynex.android.onHost
import io.github.kerynex.android.onMain
import org.junit.Assert.*
import org.junit.Test

class ActivityVisualTest {
  private fun Drawable.render(width: Int, height: Int): Bitmap {
    val pixels = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    setBounds(0, 0, width, height)
    draw(Canvas(pixels))
    return pixels
  }

  @Test
  fun receiptHasOnlyOneDescendingStroke() = onMain { context ->
    fun Bitmap.ink(x: Int, y: Int) = Color.alpha(getPixel(10 * x, 10 * y)) > 128
    for (color in listOf(Color.WHITE, Color.BLACK)) {
      fun receipt(id: Int) = checkNotNull(context.getDrawable(id)).mutate().apply { setTint(color) }.render(180, 140)
      val single = receipt(R.drawable.ic_chat_sent)
      assertTrue(single.ink(5, 9) && single.ink(12, 6))
      assertFalse(single.ink(16, 6))
      val read = receipt(R.drawable.ic_chat_read)
      assertTrue(read.ink(3, 9) && read.ink(10, 6) && read.ink(14, 6))
      assertFalse(read.ink(8, 10))
    }
  }

  @Test
  fun searchPathReversesExactlyAndFinishesOnBothDiagonals() = onMain {
    for (color in listOf(Color.BLACK, Color.WHITE)) {
      val glyph = SearchCloseDrawable(color)
      fun frame(i: Int): Bitmap {
        glyph.progress = i / 4f
        return glyph.render(120, 120)
      }
      val images = (0..4).map(::frame)
      assertTrue(images.zipWithNext().none { (a, b) -> a.sameAs(b) })
      for (i in 4 downTo 0) assertTrue(images[i].sameAs(frame(i)))
      for (x in 32..88) {
        assertEquals(color, images.last().getPixel(x, x))
        assertEquals(color, images.last().getPixel(x, 119 - x))
      }
    }
  }

  @Test
  fun confirmedRemovalHidesImmediatelyCapsBurstsAndReleasesOverlay() = onHost {
    lateinit var viewport: FrameLayout
    onActivity { host ->
      viewport = FrameLayout(host)
      host.addContentView(viewport, ViewGroup.LayoutParams(-1, -1))
    }
    awaitView("laid out viewport") { viewport.isShown && viewport.width > 130 }
    onActivity { host ->
      val bursts = BubbleBursts(viewport)
      repeat(6) { index ->
        val bubble = MessageBubble(host)
        viewport.addView(bubble)
        bubble.layout(0, 0, viewport.width, viewport.height)
        repeat(2) { bursts.remove(bubble, Color.BLACK, Color.WHITE) }
        assertEquals(View.INVISIBLE, bubble.visibility)
        assertTrue(bursts.particles <= 64)
        assertEquals(if (ValueAnimator.areAnimatorsEnabled()) minOf(index + 1, 4) else 0, bursts.size)
      }
      bursts.cancel()
      assertEquals(0, bursts.size)
    }
  }
}
