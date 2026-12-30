package io.github.kerynex.android.modules.main

import android.animation.ObjectAnimator
import android.animation.StateListAnimator
import android.animation.ValueAnimator
import android.content.res.ColorStateList
import android.graphics.Matrix
import android.graphics.Outline
import android.graphics.Rect
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.ViewOutlineProvider
import android.view.animation.LinearInterpolator
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.ScrollView
import androidx.core.animation.doOnEnd
import androidx.core.graphics.ColorUtils
import androidx.core.view.isInvisible
import androidx.recyclerview.widget.RecyclerView
import io.github.kerynex.android.R
import io.github.kerynex.android.ktv.dpf
import io.github.kerynex.android.ktv.dpi
import io.github.kerynex.android.modules.theme.colors
import io.github.kerynex.android.widgets.*
import kotlin.math.roundToInt

internal class FloatingMenu(
  private val stage: FrameLayout,
  private val body: FrameLayout,
  private val list: RecyclerView,
  onScan: () -> Unit,
  onFriend: () -> Unit,
  onGroup: () -> Unit
) {
  private val context = body.context
  private val palette = context.colors
  private val shade = ColorDrawable(palette.surface)
  private val matrix = Matrix()
  private val shape = GradientDrawable()
  private var frame = FloatingMenuMotion()
  private var animator: ValueAnimator? = null
  private var expanded = false
  private val layer = FrameLayout(context)
  private val main = ImageButton(context, null, 0)
  private val scan = action(Glyph.SCAN, R.string.menu_scan, onScan)
  private val friend = action(Glyph.ADD_FRIEND, R.string.contacts_add_friend, onFriend)
  private val group = action(Glyph.CREATE_GROUP, R.string.create_group_title, onGroup)
  private val actions = ScrollView(context)
  private val edge = Gravity.BOTTOM or Gravity.END
  private var hidden = false
  private var searchProgress = 0f
  private var slide = 0f
  private val conceal = MotionClock.Track(240L, { progress ->
    slide = MotionClock.ease.getInterpolation(progress)
    positionButton()
  })

  init {
    main.run {
      scaleType = ImageView.ScaleType.MATRIX
      setImageDrawable(context.symbol(Glyph.ADD))
      setPadding(0, 0, 0, 0)
      background = ripple(shape)
      elevation = 6.dpf
      isFocusable = true
      setOnClickListener { toggle(!expanded) }
      stateListAnimator = StateListAnimator()
        .apply {
          this.addState(intArrayOf(android.R.attr.state_pressed), ObjectAnimator.ofFloat(main, View.TRANSLATION_Z, 2.dpf)
            .setDuration(80L))
          this.addState(intArrayOf(), ObjectAnimator.ofFloat(main, View.TRANSLATION_Z, 0f)
            .setDuration(160L))
        }
      addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
        render(frame)
        positionButton()
      }
    }
    val buttons = context.column()
      .apply {
        this.gravity = Gravity.END
        this.put(scan, WRAP_CONTENT)
        this.put(friend, WRAP_CONTENT, gap = 4)
        this.put(group, WRAP_CONTENT, gap = 4)
      }
    actions.run {
      isVerticalScrollBarEnabled = false
      overScrollMode = View.OVER_SCROLL_NEVER
      isFocusable = false
      addView(buttons, WRAP_CONTENT, WRAP_CONTENT)
    }
    layer.run {
      addView(actions, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, edge)
        .apply {
          this.marginStart = 16.dpi
          this.marginEnd = 16.dpi
          this.topMargin = 8.dpi
          this.bottomMargin = 80.dpi
        })
      addView(main, FrameLayout.LayoutParams(56.dpi, 56.dpi, edge)
        .apply {
          this.marginEnd = 16.dpi
          this.bottomMargin = 16.dpi
        })
      setOnClickListener { collapse() }
      importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }
    body.addView(layer, MATCH_PARENT, MATCH_PARENT)
    body.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
      if (stage === layer.parent) {
        anchor()
      }
    }
    reset()
  }

  private fun ripple(surface: GradientDrawable) = RippleDrawable(
    ColorStateList.valueOf(ColorUtils.setAlphaComponent(palette.onPrimaryContainer, 40)), surface, null
  )

  private fun action(glyph: Glyph, title: Int, runAction: () -> Unit) =
    context.label(context.caption(title), 16, palette.onPrimaryContainer, true)
      .apply {
        this.gravity = Gravity.CENTER
        this.minHeight = 56.dpi
        this.compoundDrawablePadding = 8.dpi
        this.setCompoundDrawablesRelativeWithIntrinsicBounds(context.symbol(glyph, palette.onPrimaryContainer), null, null, null)
        this.setPaddingRelative(24.dpi + Capsule.extra, 8.dpi, 24.dpi, 8.dpi)
        this.background = ripple(GradientDrawable()
          .apply { this.setColor(palette.primaryContainer) })
        this.outlineProvider = Capsule()
        this.clipToOutline = true
        this.isFocusable = true
        this.setOnClickListener {
          if (expanded) {
            reset()
            runAction()
          }
        }
      }

  private fun anchor() {
    val bounds = Rect()
    body.getDrawingRect(bounds)
    stage.offsetDescendantRectToMyCoords(body, bounds)
    layer.setPadding(bounds.left, 0, stage.width - bounds.right, stage.height - bounds.bottom)
  }

  fun collapse(): Boolean {
    if (stage !== layer.parent) {
      return false
    }
    if (expanded) {
      toggle(false)
    }
    return true
  }

  private fun toggle(open: Boolean) {
    stop()
    expanded = open
    if (stage !== layer.parent) {
      list.stopScroll()
      anchor()
      body.removeView(layer)
      layer.background = shade
      layer.isClickable = true
      stage.getChildAt(0).importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
      stage.addView(layer, MATCH_PARENT, MATCH_PARENT)
    }
    describe(if (open) R.string.menu_close else R.string.menu_actions)
    actions.visibility = View.VISIBLE
    actions.importantForAccessibility = if (open) {
      View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
    } else {
      View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
    }
    // Reverse from the last rendered pose when a second tap interrupts the transition.
    val initial = frame
    val motion = ValueAnimator.ofFloat(0f, 1f)
    animator = motion
    motion.run {
      duration = FloatingMenuMotion.duration(open)
      interpolator = LinearInterpolator()
      addUpdateListener { render(initial.towards(open, it.animatedFraction)) }
      doOnEnd {
        if (motion === animator) {
          animator = null
          if (!open) {
            reset()
          }
        }
      }
      start()
    }
  }

  private fun describe(title: Int) {
    main.setTag(R.id.localized_description, title)
    main.contentDescription = context.getString(title)
  }

  private fun stop() {
    val previous = animator
    animator = null
    previous?.cancel()
  }

  fun hide() {
    if (hidden || stage === layer.parent) {
      return
    }
    hidden = true
    main.run {
      isClickable = false
      isFocusable = false
      importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }
    conceal.play()
  }

  fun show() {
    if (!hidden) {
      return
    }
    hidden = false
    main.run {
      isClickable = true
      isFocusable = true
      importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
    }
    conceal.play(false)
  }

  private fun positionButton() {
    // The layer clips the button and its shadow before they reach the navigation bar.
    val travel = layer.height - main.top + (stage.rootView.height - stage.height).coerceAtLeast(0) + 8.dpf
    main.translationY = travel * (slide + (1f - slide) * searchProgress)
  }

  fun setSearchProgress(progress: Float) {
    searchProgress = progress
    positionButton()
  }

  fun reset() {
    stop()
    if (conceal.active) {
      conceal.finish()
    }
    expanded = false
    render(FloatingMenuMotion())
    describe(R.string.menu_actions)
    actions.visibility = View.INVISIBLE
    actions.scrollTo(0, 0)
    if (stage === layer.parent) {
      stage.removeView(layer)
      stage.getChildAt(0).importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
      body.addView(layer, MATCH_PARENT, MATCH_PARENT)
    }
    layer.run {
      background = null
      isClickable = false
      isFocusable = false
      setPadding(0, 0, 0, 0)
    }
  }

  private fun render(next: FloatingMenuMotion) {
    frame = next
    shade.alpha = (242 * next.scrim).roundToInt()
    reveal(scan, next.scan)
    reveal(friend, next.friend)
    reveal(group, next.group)
    main.run {
      if (0 >= width) {
        return
      }
      shape.cornerRadius = 16.dpf + (width / 2f - 16.dpf) * next.button
      shape.setColor(ColorUtils.blendARGB(palette.primaryContainer, palette.primary, next.button))
      invalidateOutline()
      setColorFilter(ColorUtils.blendARGB(palette.onPrimaryContainer, palette.onPrimary, next.button))
      matrixIcon(drawable.intrinsicWidth, drawable.intrinsicHeight, next.button)
    }
  }

  private fun matrixIcon(width: Int, height: Int, fraction: Float) {
    matrix.run {
      setTranslate(-width / 2f, -height / 2f)
      postRotate(45f * fraction)
      postTranslate(main.width / 2f, main.height / 2f)
    }
    main.imageMatrix = matrix
  }

  private fun reveal(view: View, fraction: Float) {
    (view.outlineProvider as Capsule).progress = fraction
    view.invalidateOutline()
    view.isInvisible = 0f >= fraction
    view.alpha = (fraction * 2f).coerceIn(0f, 1f)
  }

  // Clip only the capsule edge. Its label and icon stay at their final scale.
  private class Capsule : ViewOutlineProvider() {
    var progress = 0f

    override fun getOutline(view: View, outline: Outline) {
      val visible = ((view.width - extra) * progress).roundToInt()
        .coerceIn(0, view.width)
      if (0 >= visible) {
        outline.setEmpty()
        return
      }
      val left = if (View.LAYOUT_DIRECTION_RTL == view.layoutDirection) 0 else view.width - visible
      outline.setRoundRect(left, 0, left + visible, view.height, minOf(visible, view.height) / 2f)
    }

    companion object {
      val extra get() = 8.dpi
    }
  }
}
