package io.github.kerynex.android.modules.login

import android.animation.ValueAnimator
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import android.view.animation.PathInterpolator
import io.github.kerynex.android.ktv.dpi
import kotlin.math.abs

internal class PasswordVisibilityDrawable(tint: Int) : Drawable() {
  private val ink = Paint(Paint.ANTI_ALIAS_FLAG)
    .apply {
      this.color = tint
      this.style = Paint.Style.STROKE
      this.strokeWidth = 1.9f
      this.strokeCap = Paint.Cap.ROUND
      this.strokeJoin = Paint.Join.ROUND
    }
  private val outline = Path()
    .apply {
      this.moveTo(2f, 12f)
      this.cubicTo(6f, 3f, 18f, 3f, 22f, 12f)
      this.cubicTo(18f, 21f, 6f, 21f, 2f, 12f)
      this.close()
      this.addCircle(12f, 12f, 3.25f, Path.Direction.CW)
    }
  private val slash = Path()
  private val gap = Path()
  private val cutout = Paint(ink)
    .apply { this.strokeWidth = 5f }
  private var progress = 1f
  private var target = 1f
  private val motion = ValueAnimator()
    .apply {
      this.interpolator = PathInterpolator(0.2f, 0f, 0f, 1f)
      this.addUpdateListener {
        this@PasswordVisibilityDrawable.progress = it.animatedValue as Float
        this@PasswordVisibilityDrawable.invalidateSelf()
      }
    }

  fun setMasked(masked: Boolean) {
    target = if (masked) 1f else 0f
    motion.cancel()
    if (target == progress || !isVisible || !ValueAnimator.areAnimatorsEnabled()) {
      jumpToCurrentState()
      return
    }
    motion.run {
      setFloatValues(progress, target)
      duration = (180 * abs(target - progress)).toLong()
      start()
    }
  }

  override fun jumpToCurrentState() {
    motion.cancel()
    progress = target
    invalidateSelf()
  }

  override fun setVisible(visible: Boolean, restart: Boolean): Boolean {
    if (!visible) {
      jumpToCurrentState()
    }
    return super.setVisible(visible, restart)
  }

  override fun getIntrinsicWidth() = 24.dpi
  override fun getIntrinsicHeight() = 24.dpi

  override fun draw(canvas: Canvas) {
    val saved = canvas.save()
    canvas.translate(bounds.left.toFloat(), bounds.top.toFloat())
    canvas.scale(bounds.width() / 24f, bounds.height() / 24f)
    if (0f < progress) {
      val end = 3f + 18f * progress
      slash.rewind()
      slash.moveTo(3f, 3f)
      slash.lineTo(end, end)
      // The clear space follows the stroke, including on translucent backgrounds.
      cutout.getFillPath(slash, gap)
      canvas.drawPath(slash, ink)
      canvas.clipOutPath(gap)
    }
    canvas.drawPath(outline, ink)
    canvas.restoreToCount(saved)
  }

  override fun setAlpha(alpha: Int) {
    ink.alpha = alpha
    invalidateSelf()
  }

  override fun setColorFilter(colorFilter: ColorFilter?) {
    ink.colorFilter = colorFilter
    invalidateSelf()
  }

  @Deprecated("Deprecated in Android")
  override fun getOpacity() = PixelFormat.TRANSLUCENT
}
