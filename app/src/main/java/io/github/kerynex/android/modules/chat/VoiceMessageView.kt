package io.github.kerynex.android.modules.chat

import android.animation.ValueAnimator
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.util.AttributeSet
import android.view.Gravity
import android.view.animation.AnimationUtils
import android.widget.FrameLayout
import android.widget.SeekBar
import android.widget.TextView
import androidx.core.graphics.withSave
import io.github.kerynex.android.R
import io.github.kerynex.android.ktv.dpf
import io.github.kerynex.android.ktv.dpi
import io.github.kerynex.android.modules.chat.recording.IconProgress
import io.github.kerynex.android.modules.theme.colors
import io.github.kerynex.android.widgets.label
import io.github.kerynex.android.widgets.press
import io.github.kerynex.android.widgets.single
import kotlin.math.ceil

internal class VoiceMessageView(context: Context, attrs: AttributeSet?, style: Int, res: Int) : FrameLayout(context, attrs, style, res) {
  constructor(context: Context, attrs: AttributeSet?, style: Int) : this(context, attrs, style, 0)
  constructor(context: Context, attrs: AttributeSet?) : this(context, attrs, 0)
  constructor(context: Context) : this(context, null)

  private val target = 48.dpi
  private val gap = 6.dpi
  private val icon = 20.dpi
  private val caption = context.label()
    .single()
    .apply {
      this.gravity = Gravity.CENTER_VERTICAL or Gravity.START
      this.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
      this.setPaddingRelative(icon + gap, 0, 0, 0)
    }
  private val timeline = SeekBar(context)
    .apply {
      val tint = ColorStateList.valueOf(context.colors.primary)
      this.contentDescription = context.getString(R.string.preview_position)
      this.thumbTintList = tint
      this.progressTintList = tint
      this.visibility = INVISIBLE
      this.isFocusableInTouchMode = false
      this.setTag(R.id.localized_description, R.string.preview_position)
      this.setPaddingRelative(12.dpi, 0, 12.dpi, 0)
    }
  private val ink = Paint(Paint.ANTI_ALIAS_FLAG)
    .apply {
      this.color = caption.currentTextColor
      this.strokeCap = Paint.Cap.ROUND
      this.strokeJoin = Paint.Join.ROUND
    }
  private val shape = Path()
  private var fraction = 0f
  private var transition: IconProgress? = null
  private var transcriptView: TextView? = null
  private var total = 1
  private var elapsed = -1
  private var pending = false
  private var tracking = false
  private var unbind: (() -> Unit)? = null

  init {
    setWillNotDraw(false)
    addView(caption)
    addView(timeline)
  }

  fun bind(durationMs: Int, transcript: String?, toggle: () -> Unit, seekStart: () -> Unit, seek: (Int) -> Unit, detach: () -> Unit) {
    unbind?.invoke()
    unbind = detach
    total = voiceSeconds(durationMs)
    reset()
    press(action = toggle)
    transcriptView?.let { removeView(it) }
    transcriptView = transcript?.takeIf { it.isNotBlank() }
      ?.let { context.label(it, 14) }
      ?.also {
        it.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
        addView(it)
      }
    timeline.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
      override fun onStartTrackingTouch(bar: SeekBar) {
        tracking = true
        seekStart()
      }

      override fun onProgressChanged(bar: SeekBar, position: Int, fromUser: Boolean) {
        if (fromUser && VISIBLE == bar.visibility) {
          display(position)
          // Keyboard and accessibility actions change progress without a touch gesture.
          if (!tracking) {
            seek(position)
          }
        }
      }

      override fun onStopTrackingTouch(bar: SeekBar) {
        if (tracking) {
          tracking = false
          seek(bar.progress)
        }
      }
    })
    requestLayout()
  }

  fun loading() {
    pending = true
    caption.text = seconds(total)
    contentDescription = context.getString(R.string.voice_loading)
    invalidate()
  }

  fun playing(positionMs: Int, durationMs: Int) {
    if (tracking) {
      return
    }
    if (VISIBLE != timeline.visibility) {
      pending = false
      timeline.visibility = VISIBLE
      contentDescription = context.getString(R.string.voice_stop, seconds(total))
      if (null == transition) {
        transition = IconProgress {
          fraction = it
          invalidate()
        }
      }
      transition?.change(true, isAttachedToWindow)
      invalidate()
    }
    val length = durationMs.coerceAtLeast(1)
    val position = positionMs.coerceIn(0, length)
    if (length != timeline.max) {
      timeline.max = length
    }
    timeline.progress = position
    display(position)
  }

  private fun seconds(value: Int) = context.getString(R.string.voice_seconds, value)

  private fun display(positionMs: Int) {
    val value = positionMs / 1000
    if (value != elapsed) {
      elapsed = value
      caption.text = seconds(value)
    }
  }

  fun reset(failed: Boolean = false) {
    pending = false
    tracking = false
    elapsed = -1
    timeline.run {
      visibility = INVISIBLE
      progress = 0
    }
    transition?.change(false, isAttachedToWindow)
    val duration = seconds(total)
    val retry = context.getString(R.string.retry)
    caption.text = if (failed) { retry } else { duration }
    contentDescription = if (failed) { retry } else { context.getString(R.string.voice_play, duration) }
    invalidate()
  }

  override fun onDetachedFromWindow() {
    unbind?.invoke()
    if (pending || VISIBLE == timeline.visibility) {
      reset()
    }
    transition?.finish()
    super.onDetachedFromWindow()
  }

  override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
    val duration = caption.paint.measureText(seconds(total))
    val retry = caption.paint.measureText(context.getString(R.string.retry))
    val textWidth = ceil(maxOf(duration, retry))
      .toInt()
    val label = caption.paddingStart + textWidth + 4.dpi
    val track = 108.dpi
    val available = if (MeasureSpec.UNSPECIFIED == MeasureSpec.getMode(widthMeasureSpec)) {
      maxOf(target, label) + gap + track
    } else {
      MeasureSpec.getSize(widthMeasureSpec)
    }
    val slot = voiceSlot(available, label, gap, target, track)
    val metrics = caption.paint.fontMetricsInt
    val rowHeight = maxOf(target, caption.lineHeight, metrics.bottom - metrics.top)
    val fixedHeight = MeasureSpec.makeMeasureSpec(rowHeight, MeasureSpec.EXACTLY)
    // Both states occupy the same measured space, even as the elapsed label changes.
    caption.layoutParams.run {
      width = slot.label
      height = rowHeight
    }
    caption.measure(MeasureSpec.makeMeasureSpec(slot.label, MeasureSpec.EXACTLY), fixedHeight)
    timeline.measure(MeasureSpec.makeMeasureSpec(slot.track, MeasureSpec.EXACTLY), fixedHeight)
    var width = slot.width
    var height = rowHeight
    transcriptView?.let {
      it.measure(MeasureSpec.makeMeasureSpec(available, MeasureSpec.AT_MOST), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
      width = maxOf(width, it.measuredWidth)
      height += 4.dpi + it.measuredHeight
    }
    setMeasuredDimension(resolveSize(width, widthMeasureSpec), resolveSize(height, heightMeasureSpec))
  }

  override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
    val rtl = LAYOUT_DIRECTION_RTL == layoutDirection
    val start = if (rtl) { width - caption.measuredWidth } else { 0 }
    val track = if (rtl) { start - gap - timeline.measuredWidth } else { caption.measuredWidth + gap }
    caption.layout(start, 0, start + caption.measuredWidth, caption.measuredHeight)
    timeline.layout(track, 0, track + timeline.measuredWidth, timeline.measuredHeight)
    transcriptView?.let {
      val x = if (rtl) { width - it.measuredWidth } else { 0 }
      val y = caption.measuredHeight + 4.dpi
      it.layout(x, y, x + it.measuredWidth, y + it.measuredHeight)
    }
  }

  override fun onDraw(canvas: Canvas) {
    super.onDraw(canvas)
    val center = caption.height / 2f
    val x = if (LAYOUT_DIRECTION_RTL == layoutDirection) { width - icon / 2f } else { icon / 2f }
    canvas.withSave {
      translate(x, center)
      scale(icon / 20f, icon / 20f)
      if (pending) {
        ink.style = Paint.Style.STROKE
        ink.strokeWidth = 2f
        val angle = (AnimationUtils.currentAnimationTimeMillis() % 900L) * 0.4f
        drawArc(-8f, -8f, 8f, 8f, angle, 260f, false, ink)
        if (ValueAnimator.areAnimatorsEnabled()) {
          postInvalidateOnAnimation()
        }
      } else {
        drawIcon(this)
      }
    }
    if (VISIBLE != timeline.visibility && 0 < timeline.width) {
      val step = timeline.width.toFloat() / WAVE.size
      ink.strokeWidth = minOf(4.dpf, step * 0.6f)
      for (index in WAVE.indices) {
        val bar = timeline.left + step * (index + 0.5f)
        val half = WAVE[index].dpf / 2f
        canvas.drawLine(bar, center - half, bar, center + half, ink)
      }
    }
  }

  private fun drawIcon(canvas: Canvas) {
    val p = fraction
    val start = -4f - 2f * p
    val end = 8f - 2f * p
    shape.run {
      rewind()
      moveTo(start, -7f + p)
      lineTo(end, -6f * p)
      lineTo(end, 6f * p)
      lineTo(start, 7f - p)
      close()
    }
    ink.style = Paint.Style.FILL_AND_STROKE
    ink.strokeWidth = 1.2f
    canvas.rotate(p * 180f)
    canvas.drawPath(shape, ink)
  }

  private companion object {
    val WAVE = intArrayOf(4, 6, 4, 12, 8, 16, 20, 12, 6, 14, 8, 4, 10, 16, 10, 6, 4)
  }
}
