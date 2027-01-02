package io.github.kerynex.android.modules.search

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import androidx.core.graphics.withSave
import io.github.kerynex.android.ktv.dpi
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

internal class SearchCloseDrawable(ink: Int) : Drawable() {
  private val size = 24.dpi
  private val inkAlpha = Color.alpha(ink)
  private val stroke = Paint(Paint.ANTI_ALIAS_FLAG)
    .apply {
      this.color = ink
      this.style = Paint.Style.STROKE
      this.strokeWidth = 1.5f
      this.strokeCap = Paint.Cap.ROUND
      this.strokeJoin = Paint.Join.ROUND
    }
  private val outline = Path()
  private var opacity = 255

  var progress = 0f
    set(value) {
      val next = value.coerceIn(0f, 1f)
      if (field == next) {
        return
      }
      field = next
      rebuild()
      invalidateSelf()
    }

  init {
    rebuild()
  }

  private fun rebuild() {
    // In handle coordinates the lens splits at A. Its opposite rim stays
    // continuous and moves towards M. Recenter the handle as it grows.
    val t = progress
    val arm = 8.17f
    val a = 1.96f
    val end = 11.15f
    val midpoint = (a + end) / 2f
    val center = midpoint * (1f - t)
    val halfHandle = (end - a) / 2f * (1f - t) + arm * t
    val chord = 11.3f * (1f - t) + arm * t
    val back = center - (midpoint - a + 11.3f) * (1f - t)
    val angle = (1f - t) * Math.PI / 2
    val sine = sin(angle).toFloat()
    val cosine = cos(angle).toFloat()
    val tangent = 2f * chord / (3f * (1f + cosine + sqrt(2f + 2f * cosine)))
    val midX = back + chord * sine / (2f * (1f + cosine))
    val midY = chord / 2f
    val tipX = back + chord * sine
    val tipY = chord * cosine
    fun half(side: Float) {
      outline.moveTo(back, 0f)
      outline.cubicTo(
        back, side * tangent,
        midX - tangent * sine, side * (midY - tangent * cosine),
        midX, side * midY
      )
      outline.cubicTo(
        midX + tangent * sine, side * (midY + tangent * cosine),
        tipX - 2f * tangent * sine * cosine, side * (tipY - tangent * (cosine * cosine - sine * sine)),
        tipX, side * tipY
      )
    }
    outline.rewind()
    half(-1f)
    half(1f)
    outline.moveTo(center - halfHandle, 0f)
    outline.lineTo(center + halfHandle, 0f)
  }

  override fun draw(canvas: Canvas) {
    val factor = minOf(bounds.width(), bounds.height()) / 24f
    canvas.withSave {
      translate(bounds.exactCenterX(), bounds.exactCenterY())
      scale(factor, factor)
      rotate(45f)
      drawPath(outline, stroke)
    }
  }

  override fun getIntrinsicWidth() = size
  override fun getIntrinsicHeight() = size
  override fun getAlpha() = opacity

  override fun setAlpha(alpha: Int) {
    opacity = alpha.coerceIn(0, 255)
    stroke.alpha = (inkAlpha * opacity / 255f).roundToInt()
    invalidateSelf()
  }

  override fun setColorFilter(filter: ColorFilter?) {
    stroke.colorFilter = filter
    invalidateSelf()
  }

  @Deprecated("Deprecated in Android")
  override fun getOpacity() = PixelFormat.TRANSLUCENT
}
