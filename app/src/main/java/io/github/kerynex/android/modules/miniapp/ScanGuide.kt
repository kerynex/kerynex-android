package io.github.kerynex.android.modules.miniapp

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import android.view.animation.LinearInterpolator
import io.github.kerynex.android.ktv.dpf
import io.github.kerynex.android.modules.theme.colors

internal class ScanGuide(context: Context, attrs: AttributeSet?, style: Int) : View(context, attrs, style) {
  constructor(context: Context, attrs: AttributeSet?) : this(context, attrs, 0)
  constructor(context: Context) : this(context, null)

  private val frame = RectF()
  private val overlay = Path()
  private val mask = Paint(Paint.ANTI_ALIAS_FLAG)
    .apply { this.color = context.colors.scannerScrim }
  private val ink = Paint(Paint.ANTI_ALIAS_FLAG)
    .apply {
      this.color = context.colors.primary
      this.strokeCap = Paint.Cap.ROUND
    }
  private var visible = false
  private var streaming = false
  private val sweep = ValueAnimator.ofFloat(0f, 1f)
    .apply {
      this.duration = 1800L
      this.repeatCount = ValueAnimator.INFINITE
      this.interpolator = LinearInterpolator()
      this.addUpdateListener { this@ScanGuide.invalidate() }
    }

  fun preview(active: Boolean) {
    streaming = active
    if (visible && active && ValueAnimator.areAnimatorsEnabled()) {
      if (!sweep.isStarted) {
        sweep.start()
      }
    } else {
      sweep.cancel()
    }
    invalidate()
  }

  override fun onVisibilityAggregated(isVisible: Boolean) {
    super.onVisibilityAggregated(isVisible)
    visible = isVisible
    preview(streaming)
  }

  override fun onDetachedFromWindow() {
    visible = false
    sweep.cancel()
    super.onDetachedFromWindow()
  }

  override fun onSizeChanged(width: Int, height: Int, oldWidth: Int, oldHeight: Int) {
    super.onSizeChanged(width, height, oldWidth, oldHeight)
    val size = minOf(width * 2f / 3f, height * 0.8f, (height - 184.dpf).coerceAtLeast(0f))
    val x = (width - size) / 2f
    val y = ((height - size) / 2f - 34.dpf).coerceAtLeast(0f)
    frame.set(x, y, x + size, y + size)
    overlay.run {
      rewind()
      fillType = Path.FillType.EVEN_ODD
      addRect(0f, 0f, width.toFloat(), height.toFloat(), Path.Direction.CW)
      addRect(frame, Path.Direction.CW)
    }
  }

  override fun onDraw(canvas: Canvas) {
    super.onDraw(canvas)
    if (!streaming || frame.isEmpty) {
      return
    }
    canvas.drawPath(overlay, mask)
    val length = minOf(20.dpf, frame.width() / 4f)
    ink.strokeWidth = 4.dpf
    val checkpoint = canvas.save()
    repeat(4) {
      canvas.drawLine(frame.left, frame.top, frame.left + length, frame.top, ink)
      canvas.drawLine(frame.left, frame.top, frame.left, frame.top + length, ink)
      canvas.rotate(90f, frame.centerX(), frame.centerY())
    }
    canvas.restoreToCount(checkpoint)
    if (sweep.isStarted) {
      ink.strokeWidth = 2.dpf
      val inset = minOf(6.dpf, frame.height() / 2f)
      val y = frame.top + inset + (frame.height() - 2f * inset) * sweep.animatedFraction
      canvas.drawLine(frame.left, y, frame.right, y, ink)
    }
  }
}
