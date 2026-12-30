package io.github.kerynex.android.modules.chat

import android.animation.ValueAnimator
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import android.os.SystemClock
import androidx.core.graphics.withRotation
import androidx.core.graphics.withSave
import io.github.kerynex.android.ktv.dpi

internal object SendingClock {
  private const val TURN = 2_000L

  // A common twelve-turn period keeps the hour hand continuous when the minute hand wraps.
  fun minute(elapsed: Long) = elapsed % (12 * TURN) * 360f / TURN
  fun hour(minute: Float) = 120f + minute / 12f
}

internal class SendingClockDrawable(private val started: Long = SystemClock.uptimeMillis()) : Drawable() {
  private val nextFrame = Runnable { invalidateSelf() }
  private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
    this.style = Paint.Style.STROKE
    this.strokeCap = Paint.Cap.ROUND
    this.strokeWidth = 1.4f
  }

  override fun draw(canvas: Canvas) {
    val now = SystemClock.uptimeMillis()
    val animate = isVisible && ValueAnimator.areAnimatorsEnabled()
    val minute = if (animate) SendingClock.minute(now - started) else 0f
    canvas.withSave {
      translate(bounds.exactCenterX(), bounds.exactCenterY())
      scale(bounds.width() / 18f, bounds.height() / 14f)
      drawCircle(0f, 0f, 5.7f, stroke)
      withRotation(minute) { drawLine(0f, 0f, 0f, -3.6f, stroke) }
      withRotation(SendingClock.hour(minute)) { drawLine(0f, 0f, 0f, -2.5f, stroke) }
    }
    // Schedule from draw so recycled and offscreen bubbles cannot run a permanent ticker.
    unscheduleSelf(nextFrame)
    if (animate) {
      scheduleSelf(nextFrame, now + 32L)
    }
  }

  override fun setVisible(visible: Boolean, restart: Boolean): Boolean {
    if (!visible) {
      unscheduleSelf(nextFrame)
    }
    return super.setVisible(visible, restart)
  }

  override fun getIntrinsicWidth() = 18.dpi
  override fun getIntrinsicHeight() = 14.dpi

  override fun setAlpha(alpha: Int) {
    stroke.alpha = alpha
    invalidateSelf()
  }

  override fun setColorFilter(colorFilter: ColorFilter?) {
    stroke.colorFilter = colorFilter
    invalidateSelf()
  }

  @Deprecated("Deprecated in Android")
  override fun getOpacity() = PixelFormat.TRANSLUCENT
}
