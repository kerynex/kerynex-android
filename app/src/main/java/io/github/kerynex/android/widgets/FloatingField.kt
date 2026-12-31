package io.github.kerynex.android.widgets

import io.github.kerynex.android.ktv.dpf
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.*
import android.text.TextPaint
import android.text.TextUtils
import android.util.AttributeSet
import android.view.animation.PathInterpolator
import androidx.appcompat.widget.AppCompatEditText
import androidx.core.widget.doAfterTextChanged
import io.github.kerynex.android.modules.theme.colors

// The actual editor keeps its hint for autofill, accessibility and the IME.
internal class FloatingField(context: Context, attrs: AttributeSet?, style: Int) : AppCompatEditText(context, attrs, style) {
  constructor(context: Context, attrs: AttributeSet?) : this(context, attrs, androidx.appcompat.R.attr.editTextStyle)
  constructor(context: Context) : this(context, null)

  private val caption = TextPaint(Paint.ANTI_ALIAS_FLAG)
  private val border = Paint(Paint.ANTI_ALIAS_FLAG)
    .apply { this.style = Paint.Style.STROKE }
  private val bounds = RectF()
  private var progress = 0f
  private var raised = false
  private var motion: ValueAnimator? = null

  init {
    background = null
    setHintTextColor(context.colors.transparent)
    setTextColor(context.colors.onSurface)
    onFocusChangeListener = OnFocusChangeListener { _, _ -> refresh() }
    doAfterTextChanged { refresh() }
  }

  private fun refresh() {
    val next = hasFocus() || !text.isNullOrEmpty()
    invalidate()
    if (next == raised) {
      return
    }
    raised = next
    motion?.cancel()
    val target = if (next) 1f else 0f
    if (!isLaidOut || !isShown || !ValueAnimator.areAnimatorsEnabled()) {
      progress = target
      return
    }
    motion = ValueAnimator.ofFloat(progress, target)
      .apply {
        this.duration = 165L
        this.interpolator = PathInterpolator(0.2f, 0f, 0f, 1f)
        this.addUpdateListener {
          this@FloatingField.progress = it.animatedValue as Float
          this@FloatingField.invalidate()
        }
        this.start()
      }
  }

  override fun onDraw(canvas: Canvas) {
    val palette = context.colors
    val direction = LAYOUT_DIRECTION_RTL == layoutDirection
    val label = hint ?: ""
    val ink = if (hasFocus()) palette.primary else palette.onSurfaceVariant
    val outline = if (hasFocus()) palette.primary else palette.outline
    caption.color = ink
    caption.textSize = textSize * (1f - 0.25f * progress)
    val visible = TextUtils.ellipsize(label, caption, (width - paddingLeft - paddingRight).coerceAtLeast(0)
      .toFloat(), TextUtils.TruncateAt.END)
    val length = caption.measureText(visible, 0, visible.length)
    val x = if (direction) width - paddingRight - length else paddingLeft.toFloat()
    val top = maxOf(10.dpf, textSize * 0.48f)
    val y = (height + top) / 2 * (1f - progress) + top * progress
    border.color = outline
    border.strokeWidth = if (hasFocus()) 2.dpf else 1.dpf
    bounds.set(1.dpf, top, width - 1.dpf, height - 1.dpf)
    val mark = canvas.save()
    canvas.translate(scrollX.toFloat(), scrollY.toFloat())
    val saved = canvas.save()
    if (0f < progress && visible.isNotEmpty()) {
      val middle = x + length / 2
      val half = (length / 2 + 4.dpf) * progress
      canvas.clipOutRect(middle - half, 0f, middle + half, top + 2.dpf)
    }
    canvas.drawRoundRect(bounds, 12.dpf, 12.dpf, border)
    canvas.restoreToCount(saved)
    canvas.drawText(visible, 0, visible.length, x, y - (caption.ascent() + caption.descent()) / 2, caption)
    canvas.restoreToCount(mark)
    super.onDraw(canvas)
  }

  override fun onDetachedFromWindow() {
    motion?.end()
    motion = null
    super.onDetachedFromWindow()
  }
}
