package io.github.kerynex.android.modules.login

import io.github.kerynex.android.ktv.dpi
import android.animation.ValueAnimator
import android.content.Context
import android.util.AttributeSet
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import androidx.core.animation.doOnEnd
import kotlin.math.roundToInt

internal class LoginOptions(context: Context, attrs: AttributeSet?, style: Int, res: Int) : FrameLayout(context, attrs, style, res) {
  constructor(context: Context, attrs: AttributeSet?, style: Int) : this(context, attrs, style, 0)
  constructor(context: Context, attrs: AttributeSet?) : this(context, attrs, 0)
  constructor(context: Context) : this(context, null)

  private var motion: ValueAnimator? = null

  fun replace(next: View, forward: Boolean) {
    motion?.end()
    val old = getChildAt(0)
    if (null == old || !isLaidOut || !ValueAnimator.areAnimatorsEnabled()) {
      removeAllViews()
      addView(next, MATCH_PARENT, WRAP_CONTENT)
      return
    }
    val start = height
    val distance = 22.dpi * if (forward == (LAYOUT_DIRECTION_LTR == layoutDirection)) 1f else -1f
    next.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
    val end = next.measuredHeight
    // A single live form owns focus and accessibility while the outgoing pixels fade.
    removeView(old)
    overlay.add(old)
    addView(next, MATCH_PARENT, WRAP_CONTENT)
    next.alpha = 0f
    layoutParams = layoutParams.apply { this.height = start }
    motion = ValueAnimator.ofFloat(0f, 1f)
      .apply {
        this.duration = 255L
        this.interpolator = PathInterpolator(0.2f, 0f, 0f, 1f)
        this.addUpdateListener { frame ->
          val t = frame.animatedValue as Float
          old.translationX = -distance * t
          old.alpha = (1f - t * 1.6f).coerceAtLeast(0f)
          next.translationX = distance * (1f - t)
          next.alpha = ((t - 0.18f) / 0.82f).coerceIn(0f, 1f)
          this@LoginOptions.layoutParams = layoutParams.apply { this.height = (start + (end - start) * t).roundToInt() }
        }
        this.doOnEnd {
          overlay.remove(old)
          next.alpha = 1f
          next.translationX = 0f
          this@LoginOptions.layoutParams = layoutParams.apply { this.height = WRAP_CONTENT }
          this@LoginOptions.motion = null
        }
        this.start()
      }
  }

  override fun onDetachedFromWindow() {
    motion?.end()
    super.onDetachedFromWindow()
  }
}
