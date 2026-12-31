package io.github.kerynex.android.modules.theme

import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import android.view.View
import androidx.core.graphics.withSave
import io.github.kerynex.android.ktv.dpi
import kotlin.math.cos

// Show the destination mode. The sun is the action available in the dark theme.
internal class DayNightDrawable(val dark: Boolean) : Drawable() {
  private val size = 24.dpi
  private val crescent = Path()
  private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    .apply { this.strokeCap = Paint.Cap.ROUND }
  private val defaultInk = paint.color
  private var tint: ColorStateList? = null
  private var drawableAlpha = 255

  var sunFraction = if (dark) 1f else 0f
    set(value) {
      if (field != value) {
        field = value
        invalidateSelf()
      }
    }

  private fun ink() = tint?.let { it.getColorForState(state, it.defaultColor) }
    ?: (callback as? View)?.context?.colors?.onSurface ?: defaultInk

  fun snapshot() = DayNightDrawable(dark)
    .also { copy ->
      copy.setTint(ink())
      copy.colorFilter = colorFilter
      copy.alpha = drawableAlpha
    }

  override fun draw(canvas: Canvas) {
    val area = bounds
    if (area.isEmpty || 0 == drawableAlpha) {
      return
    }
    val foreground = ink()
    paint.run {
      color = foreground
      alpha = (Color.alpha(foreground) * drawableAlpha + 127) / 255
      style = Paint.Style.FILL
    }
    val unit = minOf(area.width(), area.height()) / 24f
    val moon = 1f - sunFraction
    val radius = 5f + 4.5f * moon
    canvas.withSave {
      translate(area.exactCenterX(), area.exactCenterY())
      scale(unit, unit)
      rotate(-45f)
      if (0f == moon) {
        drawCircle(0f, 0f, radius, paint)
      } else {
        // Two equal-radius arcs keep the crescent cutout transparent across the moving edge.
        val angle = 58f * moon
        val offset = 2f * radius * cos(Math.toRadians(angle.toDouble()))
          .toFloat()
        crescent.run {
          rewind()
          arcTo(-radius, -radius, radius, radius, angle, 360f - 2f * angle, true)
          arcTo(offset - radius, -radius, offset + radius, radius, 180f + angle, -2f * angle, false)
          close()
        }
        drawPath(crescent, paint)
      }
      val rays = (1f - 2f * moon).coerceAtLeast(0f)
      if (0f < rays) {
        paint.run {
          style = Paint.Style.STROKE
          strokeWidth = 2f * rays
        }
        rotate(45f * rays)
        val inner = radius + 3f * rays
        repeat(8) {
          drawLine(inner, 0f, inner + 2f * rays, 0f, paint)
          rotate(45f)
        }
      }
    }
  }

  override fun getIntrinsicWidth() = size
  override fun getIntrinsicHeight() = size
  override fun getAlpha() = drawableAlpha

  override fun setAlpha(alpha: Int) {
    drawableAlpha = alpha.coerceIn(0, 255)
    invalidateSelf()
  }

  override fun setTintList(tint: ColorStateList?) {
    this.tint = tint
    invalidateSelf()
  }

  override fun isStateful() = tint?.isStateful ?: false

  override fun onStateChange(state: IntArray): Boolean {
    if (!isStateful) {
      return false
    }
    invalidateSelf()
    return true
  }

  override fun getColorFilter(): ColorFilter? = paint.colorFilter

  override fun setColorFilter(colorFilter: ColorFilter?) {
    paint.colorFilter = colorFilter
    invalidateSelf()
  }

  @Suppress("OVERRIDE_DEPRECATION")
  override fun getOpacity() = PixelFormat.TRANSLUCENT
}
