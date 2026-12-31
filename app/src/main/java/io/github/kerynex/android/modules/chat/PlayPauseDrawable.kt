package io.github.kerynex.android.modules.chat

import android.animation.ValueAnimator
import android.graphics.*
import android.graphics.drawable.Drawable

internal class PlayPauseDrawable(ink: Int) : Drawable() {
  private val brush = Paint(Paint.ANTI_ALIAS_FLAG)
    .apply { this.color = ink }
  private val path = Path()
  private var progress = 0f
  private var motion: ValueAnimator? = null

  fun playing(playing: Boolean) {
    val end = if (playing) 1f else 0f
    motion?.cancel()
    motion = ValueAnimator.ofFloat(progress, end)
      .apply {
        this.duration = 190
        this.addUpdateListener {
          this@PlayPauseDrawable.progress = it.animatedValue as Float
          this@PlayPauseDrawable.invalidateSelf()
        }
        this.start()
      }
  }

  fun stop() {
    motion?.end()
    motion = null
  }

  override fun draw(canvas: Canvas) {
    val checkpoint = canvas.save()
    canvas.translate(bounds.left.toFloat(), bounds.top.toFloat())
    canvas.scale(bounds.width() / 24f, bounds.height() / 24f)
    fun mix(start: Float, end: Float) = start + (end - start) * progress
    fun half(x: Float, y: Float, right: Float, top: Float) {
      path.reset()
      path.moveTo(x, y)
      path.lineTo(right, top)
      path.lineTo(right, 24f - top)
      path.lineTo(x, 24f - y)
      path.close()
      canvas.drawPath(path, brush)
    }
    half(mix(6f, 5f), 4f, mix(13f, 10f), mix(8f, 4f))
    half(mix(13f, 14f), mix(8f, 4f), mix(20f, 19f), mix(12f, 4f))
    canvas.restoreToCount(checkpoint)
  }

  override fun setAlpha(alpha: Int) {
    brush.alpha = alpha
    invalidateSelf()
  }

  override fun setColorFilter(colorFilter: ColorFilter?) {
    brush.colorFilter = colorFilter
    invalidateSelf()
  }

  @Deprecated("Deprecated in Android")
  override fun getOpacity() = PixelFormat.TRANSLUCENT
}
