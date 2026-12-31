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
  private var startHeight = 0

  fun replace(next: View, forward: Boolean, slide: Boolean = true) {
    finishMotion()
    val old = getChildAt(0)
    if (null == old || !isLaidOut || !isShown || !ValueAnimator.areAnimatorsEnabled()) {
      removeAllViews()
      addView(next, MATCH_PARENT, WRAP_CONTENT)
      return
    }
    startHeight = height
    val distance = 22.dpi * if (forward == (LAYOUT_DIRECTION_LTR == layoutDirection)) 1f else -1f
    removeView(old)
    if (slide) {
      // Only the incoming controls can receive focus, touches and accessibility events.
      overlay.add(old)
      next.alpha = 0f
      next.translationX = distance
    }
    addView(next, MATCH_PARENT, WRAP_CONTENT)
    val animator = ValueAnimator.ofFloat(0f, 1f)
    motion = animator
    animator.run {
      duration = 255L
      interpolator = PathInterpolator(0.2f, 0f, 0f, 1f)
      addUpdateListener { frame ->
        if (slide) {
          val t = frame.animatedValue as Float
          old.translationX = -distance * t
          old.alpha = (1f - t * 1.6f).coerceAtLeast(0f)
          next.translationX = distance * (1f - t)
          next.alpha = ((t - 0.18f) / 0.82f).coerceIn(0f, 1f)
        }
        requestLayout()
      }
      doOnEnd {
        if (slide) {
          overlay.remove(old)
          next.alpha = 1f
          next.translationX = 0f
        }
        motion = null
        requestLayout()
      }
      start()
    }
  }

  override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
    super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    // Measuring the live form also handles a keyboard resize or an error appearing mid-transition.
    val t = motion?.animatedFraction ?: return
    val height = (startHeight + (measuredHeight - startHeight) * t).roundToInt()
    setMeasuredDimension(measuredWidth, resolveSize(height, heightMeasureSpec))
  }

  fun finishMotion() {
    motion?.end()
  }

  override fun onDetachedFromWindow() {
    finishMotion()
    super.onDetachedFromWindow()
  }
}
