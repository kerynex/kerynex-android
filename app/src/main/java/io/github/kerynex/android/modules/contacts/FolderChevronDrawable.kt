package io.github.kerynex.android.modules.contacts

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import android.view.View
import androidx.annotation.ColorInt
import androidx.annotation.VisibleForTesting
import io.github.kerynex.android.ktv.dpi
import io.github.kerynex.android.widgets.MotionClock
import kotlin.math.sqrt

internal class FolderChevronDrawable(@ColorInt ink: Int, expanded: Boolean) : Drawable() {
  private val size = 24.dpi
  private val path = Path()
  private val stroke = Paint(Paint.ANTI_ALIAS_FLAG)
    .apply {
      this.color = ink
      this.style = Paint.Style.STROKE
      this.strokeCap = Paint.Cap.ROUND
      this.strokeJoin = Paint.Join.ROUND
    }
  private val inkAlpha = Color.alpha(ink)
  private var drawableAlpha = 255
  private var target = expanded
  private var fold = if (expanded) 1f else 0f
    set(value) {
      if (field != value) {
        field = value
        invalidateSelf()
      }
    }

  @get:VisibleForTesting
  internal var motion: MotionClock.Track? = null
    private set

  fun setExpanded(expanded: Boolean, animate: Boolean) {
    val changed = target != expanded
    target = expanded
    val owner = callback as? View
    if (!animate || !isVisible || (null != owner && !owner.isAttachedToWindow)) {
      finish()
      return
    }
    if (!changed) {
      return
    }
    // Reverse the running clock so another tap retraces the same arc from the current frame.
    val track = motion ?: MotionClock.Track(200L, { progress ->
      fold = MotionClock.ease.getInterpolation(progress)
    })
      .also {
        motion = it
        if (!expanded) {
          it.finish()
        }
      }
    track.play(expanded)
  }

  fun finish() {
    motion?.cancel()
    motion = null
    fold = if (target) 1f else 0f
  }

  override fun jumpToCurrentState() = finish()

  override fun setVisible(visible: Boolean, restart: Boolean): Boolean {
    if (!visible) {
      finish()
    }
    return super.setVisible(visible, restart)
  }

  override fun draw(canvas: Canvas) {
    if (bounds.isEmpty) {
      return
    }
    val unit = minOf(bounds.width(), bounds.height()) / 24f
    val x = bounds.exactCenterX()
    val y = bounds.exactCenterY()
    // The two 5 × 5 diagonals keep their length as the tips pass through horizontal.
    val rise = 5f * (2f * fold - 1f)
    val reach = sqrt(50f - rise * rise) * unit
    val tip = y + rise * unit
    path.run {
      rewind()
      moveTo(x - reach, tip)
      lineTo(x, y)
      lineTo(x + reach, tip)
    }
    stroke.strokeWidth = 2f * unit
    canvas.drawPath(path, stroke)
  }

  override fun getIntrinsicWidth() = size
  override fun getIntrinsicHeight() = size
  override fun getAlpha() = drawableAlpha

  override fun setAlpha(alpha: Int) {
    drawableAlpha = alpha.coerceIn(0, 255)
    stroke.alpha = (inkAlpha * drawableAlpha + 127) / 255
    invalidateSelf()
  }

  override fun getColorFilter(): ColorFilter? = stroke.colorFilter

  override fun setColorFilter(colorFilter: ColorFilter?) {
    stroke.colorFilter = colorFilter
    invalidateSelf()
  }

  @Suppress("OVERRIDE_DEPRECATION")
  override fun getOpacity() = PixelFormat.TRANSLUCENT
}
