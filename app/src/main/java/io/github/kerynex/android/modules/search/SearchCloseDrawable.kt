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
    // Work along the handle. The two halves of the lens open at the opposite rim
    // and straighten into one diagonal while the handle grows through their joint.
    val remaining = 1f - progress
    val reach = 1f - progress * progress
    val joint = 1.96f * reach
    val arm = 8.17f
    val chord = arm + (11.3f - arm) * remaining * remaining
    val angle = remaining * (Math.PI / 2)
    val sine = sin(angle)
      .toFloat()
    val cosine = cos(angle)
      .toFloat()

    // Two equal cubic arcs per half. Chord coordinates keep the control points
    // finite even as the radius tends to infinity at the straight end of the morph.
    val middleX = joint - chord * sine / (2f * (1f + cosine))
    val middleY = chord / 2f
    val tipX = joint - chord * sine
    val tipY = chord * cosine
    val tangent = 2f * chord / (3f * (1f + cosine + sqrt(2f + 2f * cosine)))
    fun half(side: Float) {
      outline.moveTo(joint, 0f)
      outline.cubicTo(
        joint, side * tangent,
        middleX + tangent * sine, side * (middleY - tangent * cosine),
        middleX, side * middleY
      )
      outline.cubicTo(
        middleX - tangent * sine, side * (middleY + tangent * cosine),
        tipX + 2f * tangent * sine * cosine, side * (tipY - tangent * (cosine * cosine - sine * sine)),
        tipX, side * tipY
      )
    }
    outline.rewind()
    half(-1f)
    half(1f)
    outline.moveTo(joint - arm * progress, 0f)
    outline.lineTo(arm + (11.15f - arm) * reach, 0f)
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
