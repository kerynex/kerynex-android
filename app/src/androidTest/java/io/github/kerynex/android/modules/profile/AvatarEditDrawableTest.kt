package io.github.kerynex.android.modules.profile

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AvatarEditDrawableTest {
  @Test
  fun pencilApertureMovesIntoLensAndReversesExactly() {
    val drawable = AvatarEditDrawable(Color.BLACK, Color.WHITE)
      .apply {
        this.setBounds(0, 0, 480, 480)
        this.progress = 1f
      }
    val bitmap = Bitmap.createBitmap(480, 480, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    fun frame(fraction: Float) {
      bitmap.eraseColor(Color.TRANSPARENT)
      drawable.morph = fraction
      drawable.draw(canvas)
    }
    fun ink(x: Int, y: Int) = bitmap.getPixel(120 + x * 240 / 960, 120 + y * 240 / 960)

    frame(0f)
    val pencil = bitmap.copy(Bitmap.Config.ARGB_8888, false)
    assertEquals(Color.BLACK, ink(704, 256))
    assertEquals(Color.WHITE, ink(480, 480))
    assertEquals(Color.BLACK, ink(160, 300))

    // At the middle of the fold the cap has swung left and the lens is already visible.
    frame(.58f)
    val folded = bitmap.copy(Bitmap.Config.ARGB_8888, false)
    assertEquals(Color.WHITE, ink(396, 364))
    assertEquals(Color.BLACK, ink(362, 364))
    assertEquals(Color.WHITE, ink(320, 364))

    frame(1f)
    assertEquals(Color.WHITE, ink(160, 300))
    assertEquals(Color.WHITE, ink(480, 523))
    assertEquals(Color.BLACK, ink(620, 523))
    assertEquals(Color.WHITE, ink(680, 523))
    frame(.58f)
    assertTrue(bitmap.sameAs(folded))
    frame(0f)
    assertTrue(bitmap.sameAs(pencil))
  }

  @Test
  fun bounceStartsAtTheInterruptedScaleAndSettlesInBothDirections() {
    val open = AvatarBounce.OPEN
    val close = AvatarBounce.CLOSE
    assertEquals(.90f, open.scale(6f / 47f, 1f), .001f)
    val peak = open.scale(23f / 47f, 1f)
    assertEquals(1.06f, peak, .001f)
    assertEquals(peak, close.scale(0f, peak), .001f)
    assertEquals(.92f, close.scale(22f / 36f, peak), .001f)
    assertEquals(1f, open.scale(1f, 1f), 0f)
    assertEquals(1f, close.scale(1f, peak), 0f)
  }
}
