package io.github.kerynex.android.modules.contacts

import android.animation.ValueAnimator
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import io.github.kerynex.android.ktv.dpi
import io.github.kerynex.android.modules.theme.colors
import io.github.kerynex.android.onMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

class FolderChevronDrawableTest {
  private fun frame(drawable: FolderChevronDrawable): Bitmap {
    val bitmap = Bitmap.createBitmap(240, 240, Bitmap.Config.ARGB_8888)
    drawable.setBounds(0, 0, bitmap.width, bitmap.height)
    drawable.draw(Canvas(bitmap))
    return bitmap
  }

  private fun assertDirection(bitmap: Bitmap, expanded: Boolean, ink: Int) {
    assertEquals(ink, bitmap.getPixel(120, 120))
    for (x in listOf(70, 170)) {
      assertEquals(ink, bitmap.getPixel(x, if (expanded) 170 else 70))
      assertEquals(0, Color.alpha(bitmap.getPixel(x, if (expanded) 70 else 170)))
    }
  }

  @Test
  fun immediateBindingAndFinishingRespectTheLatestFolderState() = onMain { context ->
    val ink = context.colors.onSurfaceVariant
    val arrow = FolderChevronDrawable(ink, expanded = true)
    assertEquals(24.dpi, arrow.intrinsicWidth)
    assertEquals(24.dpi, arrow.intrinsicHeight)
    assertDirection(frame(arrow), true, ink)
    arrow.setExpanded(false, animate = false)
    assertDirection(frame(arrow), false, ink)
    arrow.setExpanded(true, animate = true)
    arrow.finish()
    assertDirection(frame(arrow), true, ink)
    arrow.setExpanded(false, animate = true)
    arrow.setVisible(false, false)
    assertDirection(frame(arrow), false, ink)
  }

  @Test
  fun fixedJointOpensFlatAndRetracesTheSameFoldWhenReversed() {
    assumeTrue(ValueAnimator.areAnimatorsEnabled())
    onMain { context ->
      val ink = context.colors.primary
      val arrow = FolderChevronDrawable(ink, expanded = false)
      try {
        arrow.setExpanded(true, animate = true)
        val clock = checkNotNull(arrow.motion)
        // Hold the main loop while sampling the shared track at deterministic play times.
        clock.advance(0L)
        clock.advance(50L)
        val first = frame(arrow)
        clock.advance(100L)
        val flat = frame(arrow)
        for (x in listOf(50, 120, 190)) {
          assertEquals(ink, flat.getPixel(x, 120))
        }
        assertEquals(0, Color.alpha(flat.getPixel(70, 70)))
        assertEquals(0, Color.alpha(flat.getPixel(70, 170)))

        arrow.setExpanded(false, animate = true)
        assertTrue(flat.sameAs(frame(arrow)))
        clock.advance(150L)
        assertTrue(first.sameAs(frame(arrow)))
        clock.advance(200L)
        assertFalse(clock.active)
        assertDirection(frame(arrow), false, ink)
      } finally {
        arrow.finish()
      }
    }
  }
}
