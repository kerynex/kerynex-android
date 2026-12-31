package io.github.kerynex.android.widgets

import io.github.kerynex.android.ktv.dpi
import android.animation.ValueAnimator
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Outline
import android.util.AttributeSet
import android.view.Gravity
import android.view.View
import android.view.ViewOutlineProvider
import android.view.animation.PathInterpolator
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ProgressBar
import io.github.kerynex.android.R
import io.github.kerynex.android.modules.theme.colors
import kotlin.math.roundToInt

internal class ProgressButton(context: Context, attrs: AttributeSet?, style: Int, res: Int) : FrameLayout(context, attrs, style, res) {
  constructor(context: Context, attrs: AttributeSet?, style: Int) : this(context, attrs, style, 0)
  constructor(context: Context, attrs: AttributeSet?) : this(context, attrs, 0)
  constructor(context: Context) : this(context, null)

  private val caption = context.label(size = 16, color = context.colors.onPrimary, bold = true)
    .center()
  private val spinner = ProgressBar(context)
    .apply {
      this.isIndeterminate = true
      this.indeterminateTintList = ColorStateList.valueOf(context.colors.onPrimary)
      this.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }
  private var title = 0
  private var motion: ValueAnimator? = null
  private var fraction = 0f
  var loading = false
    set(value) {
      if (value == field) {
        return
      }
      field = value
      motion?.cancel()
      setTag(R.id.localized_description, if (value) R.string.loading else title)
      contentDescription = if (value) context.getString(R.string.loading) else caption.text
      super.setEnabled(available && !value)
      val end = if (value) 1f else 0f
      if (!isLaidOut || !isShown || !ValueAnimator.areAnimatorsEnabled()) {
        render(end)
        return
      }
      motion = ValueAnimator.ofFloat(fraction, end)
        .apply {
          this.duration = 190L
          this.interpolator = PathInterpolator(0.2f, 0f, 0f, 1f)
          this.addUpdateListener { render(it.animatedValue as Float) }
          this.start()
        }
    }
  private var available = true

  init {
    isFocusable = true
    accessibilityLiveRegion = ACCESSIBILITY_LIVE_REGION_POLITE
    minimumHeight = 48.dpi
    caption.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    caption.pad(16, 12)
    addView(caption, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER))
    val size = 26.dpi
    addView(spinner, LayoutParams(size, size, Gravity.CENTER))
    outlineProvider = object : ViewOutlineProvider() {
      override fun getOutline(view: View, outline: Outline) {
        val inset = ((width - height).coerceAtLeast(0) * fraction / 2f).roundToInt()
        outline.setRoundRect(inset, 0, width - inset, height, height / 2f)
      }
    }
    clipToOutline = true
    render(0f)
  }

  override fun getAccessibilityClassName() = Button::class.java.name

  fun destructive() {
    caption.setTextColor(context.colors.error)
    spinner.indeterminateTintList = ColorStateList.valueOf(context.colors.error)
  }

  fun setText(resource: Int) {
    title = resource
    caption.setTag(R.id.localized_text, context.caption(resource))
    setTag(R.id.localized_description, if (loading) R.string.loading else title)
    caption.setText(resource)
    if (!loading) {
      contentDescription = caption.text
    }
  }

  override fun setEnabled(enabled: Boolean) {
    available = enabled
    super.setEnabled(enabled && !loading)
    alpha = if (enabled || loading) 1f else 0.55f
  }

  override fun performClick(): Boolean = isEnabled && !loading && super.performClick()

  private fun render(value: Float) {
    fraction = value
    caption.alpha = (1f - 3f * value).coerceAtLeast(0f)
    spinner.alpha = (2f * value - 1f).coerceAtLeast(0f)
    spinner.visibility = if (0f < spinner.alpha) VISIBLE else INVISIBLE
    alpha = if (available || loading) 1f else 0.55f
    invalidateOutline()
  }

  override fun onDetachedFromWindow() {
    motion?.end()
    motion = null
    super.onDetachedFromWindow()
  }
}

internal fun Context.progressButton(title: Int, click: () -> Unit) = ProgressButton(this)
  .apply {
    this.setText(title)
    this.press(colors.primary, 24, click)
  }
