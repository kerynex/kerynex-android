package io.github.kerynex.android.modules.contacts

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import androidx.core.graphics.withSave
import io.github.kerynex.android.ktv.dpi

internal class ContactsAddDrawable(color: Int) : Drawable() {
  private val ink = Paint(Paint.ANTI_ALIAS_FLAG)
    .apply {
      this.color = color
      this.style = Paint.Style.STROKE
      this.strokeWidth = 1.6f
      this.strokeCap = Paint.Cap.ROUND
      this.strokeJoin = Paint.Join.ROUND
    }
  private val shoulders = Path()
  var progress = 0f
    set(value) {
      if (field != value) {
        field = value
        invalidateSelf()
      }
    }

  override fun draw(canvas: Canvas) {
    val p = progress
    val center = 9f + 3.4f * p
    val radius = 3f - .6f * p
    val half = 7f - 1.6f * p
    canvas.withSave {
      translate(bounds.left.toFloat(), bounds.top.toFloat())
      scale(bounds.width() / 24f, bounds.height() / 24f)
      drawCircle(center, 8f, radius, ink)
      shoulders.run {
        rewind()
        moveTo(center - half, 19f)
        lineTo(center - half, 17.6f)
        cubicTo(center - half, 12.6f, center + half, 12.6f, center + half, 17.6f)
        lineTo(center + half, 19f)
        close()
      }
      drawPath(shoulders, ink)
      // The second silhouette emerges as the main person makes room for the plus on the left.
      if (0f < p) {
        withSave {
          scale(p, p, 17f, 12f)
          drawArc(14.8f, 5.6f, 19.6f, 10.4f, -82f, 164f, false, ink)
          shoulders.run {
            rewind()
            moveTo(18.6f, 14.2f)
            quadTo(22.4f, 15.2f, 22.4f, 17.6f)
            lineTo(22.4f, 19f)
            lineTo(20f, 19f)
          }
          drawPath(shoulders, ink)
        }
      }
      plus(this, 19f, 10f, 1f - p)
      plus(this, 4.4f, 10f, p)
    }
  }

  private fun plus(canvas: Canvas, x: Float, y: Float, amount: Float) {
    if (0f >= amount) {
      return
    }
    canvas.withSave {
      translate(x, y)
      scale(amount, amount)
      rotate(90f * (1f - amount))
      drawLine(-3f, 0f, 3f, 0f, ink)
      drawLine(0f, -3f, 0f, 3f, ink)
    }
  }

  override fun getIntrinsicWidth() = 24.dpi
  override fun getIntrinsicHeight() = 24.dpi

  override fun setAlpha(alpha: Int) {
    ink.alpha = alpha
    invalidateSelf()
  }

  override fun setColorFilter(filter: ColorFilter?) {
    ink.colorFilter = filter
    invalidateSelf()
  }

  @Deprecated("Deprecated in Android")
  override fun getOpacity() = PixelFormat.TRANSLUCENT
}
