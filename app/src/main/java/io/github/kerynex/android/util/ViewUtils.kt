package io.github.kerynex.android.util

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.graphics.drawable.ColorDrawable
import android.view.View
import android.view.animation.AccelerateDecelerateInterpolator
import androidx.annotation.ColorInt
import java.util.WeakHashMap

internal object ViewUtils {
  private val highlightBlinkAnimators = WeakHashMap<View, ValueAnimator>()

  fun View.cancelHighlightBlink() {
    highlightBlinkAnimators.remove(this)
      ?.cancel()
  }

  fun View.highlightBlink(
    @ColorInt colorBeg: Int,
    @ColorInt colorEnd: Int,
    duration: Long,
    times: Int
  ) {
    cancelHighlightBlink()
    if (0L >= duration || 0 >= times || colorBeg == colorEnd || !isAttachedToWindow || !ValueAnimator.areAnimatorsEnabled()) {
      return
    }
    val colors = IntArray(times * 2 + 1) { index ->
      if (0 == index % 2) colorBeg else colorEnd
    }
    // A transient tint leaves the original drawable, ripple state and row opacity intact.
    val view = this
    val tint = ColorDrawable(colorBeg)
    val resize = View.OnLayoutChangeListener { target, _, _, _, _, _, _, _, _ ->
      tint.setBounds(0, 0, target.width, target.height)
    }
    val animator = ValueAnimator.ofArgb(*colors)
    val cleanup = object : AnimatorListenerAdapter(), View.OnAttachStateChangeListener {
      override fun onViewAttachedToWindow(v: View) {}

      override fun onViewDetachedFromWindow(v: View) {
        animator.cancel()
      }

      override fun onAnimationEnd(animation: Animator) {
        if (highlightBlinkAnimators[view] === animation) {
          highlightBlinkAnimators.remove(view)
        }
        view.removeOnAttachStateChangeListener(this)
        view.removeOnLayoutChangeListener(resize)
        view.overlay.remove(tint)
      }
    }
    tint.setBounds(0, 0, width, height)
    overlay.add(tint)
    addOnLayoutChangeListener(resize)
    addOnAttachStateChangeListener(cleanup)
    highlightBlinkAnimators[view] = animator
    animator.run {
      this.duration = duration
      interpolator = AccelerateDecelerateInterpolator()
      addUpdateListener { tint.color = it.animatedValue as Int }
      addListener(cleanup)
      start()
    }
  }
}
