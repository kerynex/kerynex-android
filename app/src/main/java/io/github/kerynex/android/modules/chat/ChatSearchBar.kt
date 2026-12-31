package io.github.kerynex.android.modules.chat

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.graphics.Rect
import android.view.MotionEvent
import android.view.View
import android.view.ViewAnimationUtils
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.animation.PathInterpolator
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.core.view.OneShotPreDrawListener
import androidx.core.view.doOnPreDraw
import androidx.core.widget.doAfterTextChanged
import io.github.kerynex.android.R
import io.github.kerynex.android.modules.theme.colors
import io.github.kerynex.android.widgets.*
import kotlin.math.hypot

internal class ChatSearchBar(
  private val heading: LinearLayout,
  private val icon: View,
  private val presenter: ChatPresenter,
  close: () -> Unit
) {
  private val context = heading.context
  private val query = context.field(R.string.chat_search)
    .apply {
      this.background = null
      this.imeOptions = EditorInfo.IME_ACTION_SEARCH or EditorInfo.IME_FLAG_NO_EXTRACT_UI
      this.textSize = 18f
      this.pad(6, 0)
      this.setOnEditorActionListener { _, action, _ ->
        if (EditorInfo.IME_ACTION_SEARCH == action) {
          this.hideIme()
          true
        } else {
          false
        }
      }
    }
  private val clear = context.iconButton(Glyph.CLOSE, R.string.chat_close_search) {
    if (query.text.isEmpty()) {
      close()
    } else {
      query.text.clear()
      focus()
    }
  }
  private val layer = context.navigationRow()
    .apply {
      this.visibility = View.INVISIBLE
      this.isClickable = true
      this.putBack(action = close)
      this.grow(query)
      this.put(clear)
    }
  val root = FrameLayout(context)
    .apply {
      this.addView(heading, MATCH_PARENT, WRAP_CONTENT)
      this.addView(layer, MATCH_PARENT, MATCH_PARENT)
    }
  var opened = false
    private set
  private var reveal: Animator? = null
  private var tint: ValueAnimator? = null
  private var color = context.colors.surface
  private var preparing: OneShotPreDrawListener? = null
  private var touchX: Int? = null
  private var touchY: Int? = null
  private var x = 0
  private var y = 0
  private val begin = Runnable {
    layer.clipBounds = null
    if (opened && layer.isAttachedToWindow) {
      animate(true)
    }
  }

  init {
    query.doAfterTextChanged { text ->
      val description = if (text.isNullOrEmpty()) R.string.chat_close_search else R.string.chat_clear_search
      clear.run {
        contentDescription = context.getString(description)
        setTag(R.id.localized_description, description)
      }
      if (opened) {
        presenter.setSearchQuery(text.toString())
      }
    }
    icon.setOnTouchListener { _, event ->
      when (event.actionMasked) {
        MotionEvent.ACTION_DOWN   -> {
          touchX = event.x.toInt()
          touchY = event.y.toInt()
        }
        MotionEvent.ACTION_CANCEL -> {
          touchX = null
          touchY = null
        }
      }
      false
    }
  }

  fun show(enabled: Boolean) {
    if (enabled == opened) {
      return
    }
    opened = enabled
    val interrupted = null != reveal || null != preparing || null != layer.clipBounds
    cancel()
    query.isFocusableInTouchMode = false
    query.isFocusable = false
    if (!enabled) {
      query.hideIme()
      query.text.clear()
      presenter.closeSearch()
    }
    heading.visibility = View.VISIBLE
    heading.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
    layer.visibility = View.VISIBLE
    if (interrupted || !layer.isAttachedToWindow || !layer.isHardwareAccelerated ||
      0 >= layer.width || 0 >= layer.height || !ValueAnimator.areAnimatorsEnabled()
    ) {
      settle(enabled)
      return
    }
    if (enabled) {
      // Record the formerly invisible layer with an empty clip before its first hardware reveal.
      paint(context.colors.primaryContainer)
      layer.clipBounds = Rect()
      preparing = layer.doOnPreDraw {
        preparing = null
        layer.postOnAnimation(begin)
      }
    } else {
      fade(context.colors.primaryContainer)
      animate(false)
    }
  }

  private fun animate(open: Boolean) {
    val origin = IntArray(2)
    val target = IntArray(2)
    icon.getLocationInWindow(origin)
    layer.getLocationInWindow(target)
    if (open) {
      x = (touchX ?: (icon.width / 2)) - icon.width / 2
      y = (touchY ?: (icon.height / 2)) - icon.height / 2
      touchX = null
      touchY = null
    }
    val centerX = (origin[0] - target[0] + icon.width / 2 + x).coerceIn(0, layer.width)
    val centerY = (origin[1] - target[1] + icon.height / 2 + y).coerceIn(0, layer.height)
    val radius = hypot(maxOf(centerX, layer.width - centerX)
      .toFloat(), maxOf(centerY, layer.height - centerY)
        .toFloat()) + 1f
    val animator = ViewAnimationUtils.createCircularReveal(
      layer, centerX, centerY, if (open) 0f else radius, if (open) radius else 0f
    )
    reveal = animator
    animator.run {
      duration = if (open) 300L else 240L
      interpolator = PathInterpolator(.4f, 0f, .2f, 1f)
      addListener(object : AnimatorListenerAdapter() {
        override fun onAnimationEnd(animation: Animator) {
          if (reveal === animation) {
            reveal = null
            settle(open, smooth = open)
          }
        }
      })
      start()
    }
  }

  private fun paint(value: Int) {
    color = value
    layer.setBackgroundColor(value)
  }

  private fun fade(target: Int) {
    tint?.cancel()
    tint = ValueAnimator.ofArgb(color, target)
      .apply {
        this.duration = 150L
        this.addUpdateListener { paint(it.animatedValue as Int) }
        this.start()
      }
  }

  private fun focus() {
    if (opened && layer.isShown && query.requestFocus()) {
      context.getSystemService(InputMethodManager::class.java)
        .showSoftInput(query, 0)
    }
  }

  private fun settle(requestFocus: Boolean, smooth: Boolean = false) {
    heading.visibility = if (opened) View.INVISIBLE else View.VISIBLE
    heading.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
    layer.visibility = if (opened) View.VISIBLE else View.INVISIBLE
    if (smooth) {
      fade(context.colors.surface)
    } else {
      tint?.cancel()
      paint(context.colors.surface)
    }
    query.isFocusableInTouchMode = opened
    if (requestFocus) {
      focus()
    }
  }

  private fun cancel() {
    preparing?.removeListener()
    preparing = null
    layer.removeCallbacks(begin)
    layer.clipBounds = null
    val running = reveal
    reveal = null
    running?.cancel()
    tint?.cancel()
    tint = null
  }

  fun stop() {
    cancel()
    settle(false)
    if (query.hasFocus()) {
      query.hideIme()
    }
  }
}
