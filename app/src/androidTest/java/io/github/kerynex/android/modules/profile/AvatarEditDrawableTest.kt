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
        setBounds(0, 0, 480, 480)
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

    frame(.5f)
    assertEquals(Color.WHITE, ink(592, 389))
    assertEquals(Color.BLACK, ink(662, 389))
    assertEquals(Color.WHITE, ink(704, 256))

    frame(1f)
    assertEquals(Color.WHITE, ink(160, 300))
    assertEquals(Color.WHITE, ink(480, 523))
    assertEquals(Color.BLACK, ink(620, 523))
    assertEquals(Color.WHITE, ink(680, 523))
    frame(0f)
    assertTrue(bitmap.sameAs(pencil))
  }
}
